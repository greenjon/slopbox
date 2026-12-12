# Update check: notes (parked)

Status: **not started, parked 2026-12-12.** The open question is whether Folkbox should use the network at all.

## The main decision: network access

Folkbox has no `INTERNET` permission today. The only network use an update check would bring is the check itself,
and "never touches the network" is a selling point for an offline, Rockbox-style player. Adding the permission is
visible to users: it appears in the F-Droid listing and in Android's app info. Opening a link in the browser, as the
About screen's Website and Donate lines do, needs no permission.

If we go ahead, the check should be **off by default**, with a one-time question on the first launch after the
update that adds it ("Check once a day for new versions? Yes / No"), and a setting under System afterwards.

## F-Droid

- F-Droid ships our own signed APK, because the build is reproducible (see `docs/fdroid/README.md`). So the F-Droid
  APK and the GitHub APK must be byte-identical apart from the signature, and we can't ship an F-Droid flavour
  without the checker. Whatever we add ships to everyone.
- Update checkers are usually accepted on F-Droid if they can be turned off and only point to a download, without
  installing anything. Check the current inclusion policy and anti-features list before building. Querying GitHub
  might also count as relying on a non-free network service.
- Upside: F-Droid and GitHub installs share our signing key, so one download link works for every user. F-Droid
  usually publishes a few days after the GitHub release, so F-Droid users may hear about a version before F-Droid
  has it.

## Design sketch

- **Source:** a static `version.json` on folkbox.greenjon.com, written by `scripts/release.sh`, e.g.
  `{"versionCode": 14, "versionName": "1.7.0", "url": "https://github.com/greenjon/folkbox/releases/tag/v1.7.0", "notes": "..."}`.
  Hosting it on our own site means no GitHub API rate limit, it survives a repo rename, and GitHub doesn't see our
  users. Fallback: `https://api.github.com/repos/<owner>/<repo>/releases/latest`.
- **Compare** `versionCode` (an integer), not version strings.
- **Download** opens the release page in the browser. No in-app download or install: that needs
  `REQUEST_INSTALL_PACKAGES`, which F-Droid and Play both frown on.
- **Automatic check:** at most once a day, when the app comes to the foreground. No background job, because a music
  player is opened often enough. If a newer version is out, show an in-app prompt, not a system notification:
  "Folkbox 1.7.0 is available", the notes, and **Download / Skip this version / Later**. "Skip this version" stores
  that versionCode. "Skip all update checks" is the setting turned off.
- **Manual check:** a "Check for updates" line on the About screen, which works even with automatic checks off. It
  shows "You're up to date", "1.7.0 is available → Download", or "Couldn't reach the server".
- **Failures** are silent for the automatic check and only reported by the manual one.

## When we build it

- `docs/DIFFERENCES.md`: Rockbox has no update check.
- Manual: the setting, the prompt, and the About line.
- README, store text and the website: change anything that says Folkbox works without a network.
- `release.sh`: write and publish `version.json` after the GitHub release exists, so the link never points to a
  missing release.
