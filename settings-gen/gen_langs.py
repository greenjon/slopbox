# Per-language assets: what each of Rockbox's languages changes from English.
#
# For every .lng Rockbox built, settings_dump runs with it loaded (Rockbox's
# own lang_core_load()), and this keeps the strings and the settings' value
# labels that differ from English:
#   langs/<file>.json  {"rtl": 0|1, "strings": {LANG_*: text}, "labels": {index: [[value, text]...]},
#                       "voice": {id: text}}
#   "voice" is the <voice> text (genlang -o, after updatelang as Rockbox's build
#   does) of the ids Folkbox speaks with Android's text-to-speech (VOICE_IDS).
#   langs/index.json   [{"file", "locale", "name"}], Rockbox Utility's language table
#                      (utils/rbutilqt/rbutil.ini [languages]) for the languages there are files for.
#
# SPDX-License-Identifier: GPL-2.0-or-later
import json, os, re, subprocess, sys, tempfile

exe, lngdir, english_json, rb, outdir, target = sys.argv[1:7]

# What Folkbox says: misc.c's battery announcement and talk_timedate().
VOICE_IDS = {"LANG_BATTERY_TIME", "VOICE_PERCENT", "LANG_CURRENT_TIME", "LANG_UNKNOWN"}


def voice_strings(lang):
    """The <voice> text of VOICE_IDS for one language, as Rockbox's voice build reads it."""
    english = os.path.join(rb, "apps/lang/english.lang")
    with tempfile.NamedTemporaryFile(suffix=".lang") as tmp:
        subprocess.run([os.path.join(rb, "tools/updatelang"), english,
                        os.path.join(rb, "apps/lang", lang + ".lang"), tmp.name], check=True, capture_output=True)
        out = subprocess.run([os.path.join(rb, "tools/genlang"), "-e=" + english, "-t=" + target, "-o", tmp.name],
                             check=True, capture_output=True, text=True).stdout
    voice, cur = {}, None
    for line in out.splitlines():
        if line.startswith("id: "):
            cur = line[4:].strip()
        elif line.startswith("voice: ") and cur in VOICE_IDS:
            t = line[7:].strip().strip('"').strip()
            if t:
                voice[cur] = t
    return voice

en = json.load(open(english_json))
names = en["lang_names"]
en_labels = {s["index"]: s.get("labels") for s in en["settings"]}
os.makedirs(outdir, exist_ok=True)

files = sorted(f[:-4] for f in os.listdir(lngdir) if f.endswith(".lng"))
for f in files:
    raw = subprocess.run([exe, os.path.join(lngdir, f + ".lng")], capture_output=True, text=True, check=True).stdout
    raw = re.sub(r'"@0x[0-9a-f]+"', "null", raw.replace('"@(nil)"', "null"))
    d = json.loads(raw)
    strings = {names[i]: t for i, t in enumerate(d["lang_strings"])
               if i < len(names) and t and t != en["lang"].get(names[i])}
    labels = {str(s["index"]): s["labels"] for s in d["settings"]
              if s.get("labels") and s["labels"] != en_labels.get(s["index"])}
    with open(os.path.join(outdir, f + ".json"), "w") as o:
        json.dump({"rtl": d["rtl"], "strings": strings, "labels": labels, "voice": voice_strings(f)}, o,
                  ensure_ascii=False, separators=(",", ":"))

# Rockbox Utility's table: locale=file,native name.
index, inlangs = [], False
for line in open(os.path.join(rb, "utils/rbutilqt/rbutil.ini"), encoding="utf-8"):
    line = line.strip()
    if line.startswith("["):
        inlangs = line == "[languages]"
        continue
    m = re.match(r"([A-Za-z_]+)=([^,]+),(.+)", line) if inlangs else None
    if not m:
        continue
    locale, f, name = m.groups()
    # rbutil.ini's names for two files that are named differently in apps/lang.
    f = {"ukranian": "ukrainian", "moldavian": "moldoveneste"}.get(f, f)
    if f in files:
        index.append({"file": f, "locale": locale, "name": name})
listed = {e["file"] for e in index}
for f in files:
    if f not in listed:
        index.append({"file": f, "locale": "", "name": f})
with open(os.path.join(outdir, "index.json"), "w") as o:
    json.dump(index, o, ensure_ascii=False, indent=0)
print(f"{len(files)} languages -> {outdir}")
