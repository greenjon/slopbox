#!/usr/bin/env python3
"""Build the Folkbox website (folkbox.greenjon.com) into build/website; scripts/publish_site.sh publishes it.

Landing page: website/templates/index.html + website/assets, with images made from docs/logo and
              fastlane/metadata (the store listing's icon, feature graphic and screenshots).
Manual:       docs/manual, plus docs/DIFFERENCES.md, built with MkDocs Material into <out>/manual/.

Layout, the web ring strip, header and footer come from greenjon-web's kit (a sibling checkout, or $GREENJON_WEB).
Needs Pillow and PyYAML, and mkdocs with mkdocs-material on PATH.
Usage: python3 scripts/build_website.py [--out DIR]
"""
import argparse
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

import yaml
from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
WEB = ROOT / "website"
GITHUB_URL = "https://github.com/greenjon/folkbox"
SITE_HOST = "folkbox.greenjon.com"
SITE_URL = f"https://{SITE_HOST}"
STORE = ROOT / "fastlane/metadata/android/en-US/images"
KIT = Path(os.environ.get("GREENJON_WEB", ROOT.parent / "greenjon-web")) / "kit"
if not (KIT / "sitekit.py").exists():
    sys.exit(f"greenjon-web's kit not found at {KIT}: clone github.com/greenjon/greenjon-web next to this repo, or set GREENJON_WEB")
sys.path.insert(0, str(KIT))
import sitekit  # noqa: E402

SITE = sitekit.Site(
    id="folkbox", name="Folkbox", host=SITE_HOST,
    nav=[("Features", "#features"), ("Manual", "manual/"), ("Source", GITHUB_URL)],
    cta=("Download", "#download"),
    footer=f"""<p>Folkbox is free software under the GNU General Public License, version 2 or later. The manual is under the GNU FDL. Rockbox's full credits are in the app (System › Credits).</p>
      <p><a href="{GITHUB_URL}">Source code</a> · <a href="{GITHUB_URL}/issues">Report a problem</a> · <a href="manual/">Manual</a></p>""")


def latest_release() -> str:
    """Newest vX.Y.Z tag: the release the download button points at (its APK is folkbox-vX.Y.Z.apk)."""
    tags = subprocess.run(["git", "-C", str(ROOT), "tag", "--list", "v*.*.*", "--sort=-v:refname"],
                          check=True, capture_output=True, text=True).stdout.split()
    if not tags:
        sys.exit("no vX.Y.Z tag: nothing to link the download button to")
    return tags[0]


def resize(src: Path, dst: Path, width: int, fmt: str = "WEBP") -> None:
    img = Image.open(src)
    if img.width > width:
        img = img.resize((width, round(img.height * width / img.width)), Image.LANCZOS)
    dst.parent.mkdir(parents=True, exist_ok=True)
    img.save(dst, fmt, quality=85) if fmt == "WEBP" else img.save(dst, fmt, optimize=True)


def build_images(out: Path) -> None:
    img = out / "assets/images"
    resize(ROOT / "docs/logo/folkbox-logo.png", img / "logo.webp", 1200)
    resize(STORE / "icon.png", img / "icon.png", 192, "PNG")
    resize(STORE / "icon.png", img / "favicon.png", 32, "PNG")
    shutil.copy(STORE / "featureGraphic.png", img / "og.png")
    for shot in sorted((STORE / "phoneScreenshots").glob("*.png")):
        resize(shot, img / f"screen-{shot.stem}.webp", 540)


def stage_manual(stage: Path) -> None:
    """docs/manual as a MkDocs docs dir: README.md becomes the home page, DIFFERENCES.md comes along."""
    shutil.copytree(ROOT / "docs/manual", stage)
    (stage / "README.md").rename(stage / "index.md")
    (stage / "COPYING-MANUAL").rename(stage / "COPYING-MANUAL.txt")
    shutil.copy(ROOT / "docs/DIFFERENCES.md", stage / "differences.md")
    for md in stage.glob("*.md"):
        text = md.read_text()
        text = text.replace("](../DIFFERENCES.md)", "](differences.md)").replace("](COPYING-MANUAL)", "](COPYING-MANUAL.txt)")
        md.write_text(text)
    (stage / "assets").mkdir()
    shutil.copy(WEB / "assets/css/manual.css", stage / "assets/manual.css")
    resize(STORE / "icon.png", stage / "assets/icon.png", 96, "PNG")
    resize(STORE / "icon.png", stage / "assets/favicon.png", 32, "PNG")


def build_manual(out: Path) -> None:
    cfg = yaml.safe_load((WEB / "mkdocs.yml").read_text())
    cfg["site_url"] = f"{SITE_URL}/manual/"
    cfg["repo_url"] = GITHUB_URL
    with tempfile.TemporaryDirectory() as tmp:
        stage = Path(tmp) / "docs"
        stage_manual(stage)
        cfg["docs_dir"] = str(stage)
        cfg["site_dir"] = str(out / "manual")
        conf = Path(tmp) / "mkdocs.yml"
        conf.write_text(yaml.safe_dump(cfg, sort_keys=False))
        subprocess.run(["mkdocs", "build", "-q", "--strict", "-f", str(conf)], check=True)


def build_landing(out: Path, release: str) -> None:
    subs = sitekit.chrome(SITE) | {"{{GITHUB_URL}}": GITHUB_URL, "{{VERSION}}": release.removeprefix("v"), "{{TAG}}": release}
    sitekit.write_page(WEB / "templates/index.html", out / "index.html", subs)
    shutil.copytree(WEB / "assets", out / "assets", dirs_exist_ok=True, ignore=shutil.ignore_patterns("manual.css"))
    pages = ["", "manual/"] + [
        f"manual/{p.parent.relative_to(out / 'manual')}/"
        for p in sorted((out / "manual").rglob("index.html"))
        if p.parent not in (out / "manual", out / "manual/search")
    ]
    sitekit.finalize(out, SITE, pages)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=str(ROOT / "build/website"))
    out = Path(ap.parse_args().out).resolve()
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    release = latest_release()
    build_manual(out)
    build_landing(out, release)
    build_images(out)
    print(f"Site built in {out} (download button: {release}). Publish with scripts/publish_site.sh.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
