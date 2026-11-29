# The family fork (KasperHonore/couch-tv)

This repository is a **fork** of couch-tv ([Seagey/couch-tv](https://github.com/Seagey/couch-tv), "upstream"). It stays
a fork: upstream's work keeps coming in, and the family's own features stay on top of it. Read this before changing
branches, merging, versioning or releasing.

## The two branches

| Branch | What it is | Rule |
|---|---|---|
| `main` | An exact copy of upstream's `main`. | **Never commit family work here.** Only sync it from upstream. |
| `family` | The default branch: upstream plus every family feature. | All family work goes here, and every family release is built from here. |

Remotes on the owner's computer: `origin` is upstream (Seagey/couch-tv), `fork` is this fork (KasperHonore/couch-tv).
A change meant for upstream starts on a new branch from `main` (a clean copy), never from `family`. Other builds may come later
(a `homelab` branch, say): see More variants later below.

## Taking in upstream's new work (do this regularly)

1. **Sync `main`:** `gh repo sync KasperHonore/couch-tv -b main` (or GitHub's Sync fork button while viewing `main`),
   then locally: `git fetch origin fork && git checkout main && git merge --ff-only origin/main`.
2. **Merge into `family`:** `git checkout family && git merge --no-ff main`.
3. **Resolve conflicts** with the rules below: keep upstream's change *and* the family's.
4. **Run the tests** (below) and fix what the merge broke.
5. **New version** (below), commit, `git push fork family`, then `sh scripts/release-fork.sh`.
6. **The TV updates itself:** Home settings, Updates, Check for updates now, Update to.

Never rebase `family` onto `main`, and never squash the merge: merging keeps every family change as it was, so the
next sync only has to handle upstream's new commits.

### Where merges conflict, and how to resolve them

- **`on-tv/android/app/build.gradle.kts`, the version:** keep the family numbering (below), applied to upstream's new
  version. Keep the comment above it.
- **`tv-home/web/i18n.js`:** Danish (`S.da`) exists only in the family fork. Every word upstream adds in English needs
  its Danish (`test_danish_i18n.js` names the missing ones). The family also added words to zh-CN, pl, ar, ro and ko.
  When upstream removes a word from English, remove it from `da` and `ko` too (`test_ko_i18n.js` says which).
- **`tv-home/web/app.js`:** most family code sits behind `redesignOn()` (the on-TV new layout, `html.redesign`) or
  `ON_TV`, so upstream's other looks are left alone. Keep both sides. Known meeting points:
  - `START_FOCUS`: the on-TV app starts on the first app (`ON_TV ? "apps" : <upstream's default>`).
  - Card renderers: keep upstream's markup with the family's `plexCls(it)` and `barOf(it)` (Plex cards and time left).
- **`tv-home/web/app.css`:** the family's sections are at the end (`==== redesign: ...`). When both sides add at the
  end, keep both: upstream's first, then the family's.
- **Tests that copy code out of `app.js`** (vm harnesses such as `test_home_idle.js`, `test_clip_idle_screensaver.js`,
  `test_loop_look.js`, `test_shelf_follows_app.js`, `test_photo_meta_line.js`) need stubs for family names they now
  meet (`redesignOn`, `FRAME`, `PHOTO_CAP_ALBUM`, `t`...). Tests that read the source with a regex may need a family
  alternative in that regex.

## Versions

`versionName` = upstream's version plus a fourth number of the family's own; `versionCode` = 100 x upstream's code +
that number. Upstream 0.13.19 (code 32) gives 0.13.19.1 (3201), 0.13.19.2 (3202) and so on. After a merge with a new
upstream version, start again at `.1`. The TV only installs a higher `versionCode`, signed with the same key.

## Releases and the TV

- `sh scripts/release-fork.sh` (`DRY_RUN=1` first) checks for private data (`scripts/privacy-scan.sh`), builds both
  APKs, checks they carry the family key and publishes `v<versionName>` on this fork. It needs the commit pushed to
  `fork` first.
- The signing key lives outside the repo: `~/.couchtv/release.keystore` and `release-keystore-password.txt`
  (SHA-256 `7235ebb4…73ae`). Never commit them. Back them up: without them no update can reach the TV again.
- The TV (a Chromecast with Google TV, the watch APK) updates from this fork's latest release (`UpdateRules.REPO`).
  Since 0.13.18.3 it installs through Android's own installer when the app's ADB link is not set up, then reopens
  Couch TV and rebinds the Home button watch by itself. Install with a cable only when updating cannot work.

## What only the family fork has (do not drop it in a merge)

- **Updates:** `UpdateRules.REPO` = this fork; no upstream Downloader code or help QR; `src/github/AndroidManifest.xml`
  (`REQUEST_INSTALL_PACKAGES`, `Update$Result`); Android's installer path, the reopen after an update and the watch
  rebind in `Update.kt` and `App.kt` (`BootReceiver`).
- **Immich** (`Immich.kt`, `on-tv/web/immich.html`): album backgrounds, several albums, the cache and offline use,
  the order (shuffle, oldest, newest), photo pairs, captions with the album and who added the photo, Photo information.
- **Plex** (`Plex.kt`): per-person linking, Plex Home users, Switch Plex user, Plex cards in Continue watching.
- **The on-TV layout** (`html.redesign`): clock, glass controls, the app row, captions, idle fade, the picture frame.
- **Households and profiles** (Phase 1: `Household.kt`, `Effective.kt`, `Session.kt`), People in Home settings.
- **Danish** throughout, including the Immich phone page.
- **YouTube button with launcherx off** (#3, `WatchKeys.kt`, `WatchService.kt`): while Google TV's home is switched
  off, the Home button watch catches `KEYCODE_BUTTON_3` (Android hands it to launcherx) and opens YouTube itself. Watch build only, with the Home button watch on.
- **Only home guard** (issue #1, `HomeGuard.kt`): `App.setHomeEnabled(off)` is refused while Couch TV is the only HOME
  left (Google's home and setup app switched off; FallbackHome and setup wizards do not count). Setup says it stays on,
  `POST /api/home {"on": false}` answers 409 `only_home`. Opt in by switching Google's home off; upstream's rule stays the default.
- `scripts/privacy-scan.sh` allows plex.tv's `api/home/users` path and the made-up example addresses in the tests.

Background and decisions: `docs/PRODUCT_SPECIFICATION.md` and `docs/SPEC-GAP-ANALYSIS.md`.

## More variants later (a "homelab" build, say)

`family` may not stay the only build. A future variant (for example `homelab`) follows the same pattern:

- **Its own long-lived branch**, named after it (`homelab`). Branch it from `family` when it builds on the family
  features, or from `main` when it is a different take on plain upstream. Write down which in this file.
- **Upstream flows down, never up:** `main` (upstream) merges into `family`; a variant based on `family` merges
  `family` in after that; a variant based on `main` merges `main` in directly. Never merge a variant back into
  `family` or `main`. A change all variants want is made on the lowest branch they share and merged down.
- **Keep the releases apart.** Each TV's updater takes this fork's latest release (`UpdateRules.REPO`, GitHub's
  `releases/latest`), so two variants published on the same fork would be offered to each other's TVs. Before the
  second variant's first release, pick one of these and record it here:
  1. **Its own fork or repository** (simplest): `UpdateRules.REPO` on that branch points to it.
  2. **Its own tag prefix on this fork** (`homelab-v0.13.19.1`), and `UpdateRules` on each branch only takes its own
     prefix (the family keeps `v...`). The family's updater needs that change *before* the first homelab release.
  3. **Its own app id** (`applicationId`), so it installs beside the family build instead of over it.
- **Versions:** the same rule (upstream's version plus the variant's own fourth number). Separate releases (option 1
  or 2) keep their counters apart; on one shared tag list the fourth numbers must never repeat.
- **Its own section in this file:** what only that variant has, its key, where its TVs update from, and its
  known test failures, as the family has above.
- `scripts/release-fork.sh` publishes `v<versionName>` on this fork: a variant on this fork needs its own release
  script or a parameter for its tag prefix.

## Tests

```sh
for t in tests/*.js; do node "$t" > /dev/null 2>&1 || echo "FAIL $t"; done
COUCHTV_PLAYWRIGHT=build/pw node tests/<name>_browser.mjs          # browser tests (Playwright in build/pw)
sh tv-home/android/gradlew -p on-tv/android testGithubWatchUnitTest assembleGithubWatch
```

Failing for reasons outside the family fork (seen 29 Nov 2026): `HomeKeyRulesTest` (2 tests, Windows only) and
`test_keep_watching_poster_browser.mjs` (also fails on upstream's own `main`). Compare with upstream's `main` in a
separate worktree before treating a failure as the merge's.
