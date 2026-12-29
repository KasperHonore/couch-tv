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
- **Remote buttons** (#9; `RemoteButtons.kt`, `RemoteButtonsRules.kt`, `RemoteProfiles.kt`, app.js `rb*`): Home settings,
  Remote and buttons, Remote buttons. Learn a button, pick what it does; kept per remote (vendor:product, key, scan code).
  The BenQ GP520 remote (`RB_BENQ`, positions from its manual's page 21) and the Chromecast Voice Remote G9N9N (`RB_CHROMECAST`) have their own line art (`RB_REMOTES`). On the Chromecast only YouTube and Netflix can change: Input is infrared to the TV, and Android takes the Assistant button (`KEY_SEARCH`) before the watch's key filter. On the BenQ every button can change except Voice search (`KEY_SEARCH` too). The watch filters keys only
  while a button is set or being learned. The YouTube button (#3) is caught only where `BUTTON_3` is launcherx's global
  key (#8), and no screen asks for the watch where Couch TV already holds Home with every Google home off (#7).
- **Moonfin starts fresh** (`LaunchRules.kt`, `Tv.launchIntent`, `Tv.launchPackage`): opened from Couch TV, Moonfin always
  starts from its first screen, so it asks who is watching (and for a Plex PIN); brought back from the background it
  does not. Already on screen, it is left alone. Moonfin's own settings do the asking: Auto Login Disabled, Always
  Authenticate on.
- **Only home guard** (issue #1, `HomeGuard.kt`): `App.setHomeEnabled(off)` is refused while Couch TV is the only HOME
  left (Google's home and setup app switched off; FallbackHome and setup wizards do not count). Setup says it stays on,
  `POST /api/home {"on": false}` answers 409 `only_home`. Opt in by switching Google's home off; upstream's rule stays the default.
- **Google home off** (#2, #4; `GoogleHome.kt`, `GoogleHomeRules.kt`): an opt-in way round upstream's "never switch off the
  Google TV home", described below.
- `scripts/privacy-scan.sh` allows plex.tv's `api/home/users` path and the made-up example addresses in the tests.

Background and decisions: `docs/PRODUCT_SPECIFICATION.md` and `docs/SPEC-GAP-ANALYSIS.md`.

## Google home off (#2, #4)

Upstream's rule stays the default: the app never switches the Google TV home off by itself, and AGENTS.md still says
never to. The owner chose otherwise for the family's Chromecast with Google TV 4K (Android 14): with `launcherx` and
`setupwraith` disabled for user 0, Couch TV's `.HomeAlias` is the only real home. Two cold reboots there went
`FallbackHome`, then Couch TV, with an empty crash buffer and about 200 MB more memory free.

- **The setting:** `google_home_off` in Store, off by default. While it is on, `BridgeService.reenableStockHome()` (App.kt)
  does nothing (it logs why), `App.setHomeEnabled(false)` keeps Couch TV's home on, and `POST /api/home {"on": false}`
  answers 409. The page also treats the Google home as off when `launcherx` is found disabled, so the undo still shows
  after the setting is lost with the app's data (a reinstall or Clear data loses the setting, and then the next start
  with the ADB link switches both back on, as upstream does).
- **The action, Switch the Google home off:** Setup (Settings, Undo Couch TV), Home settings, About (`window.TVGH`), and
  `GET`/`POST /api/googlehome` (`{"off": true}`, JSON only, a paired phone). Offered only on a Google TV (`launcherx`
  installed), the Home button (watch) build, Couch TV's own ADB link connected, and `.HomeAlias` on and holding the home.
  OK twice runs over `Adb.shell`, in the tested order: `cmd package set-home-activity <package>/.HomeAlias`,
  `pm disable-user --user 0 com.google.android.tungsten.setupwraith`, `pm disable-user --user 0
  com.google.android.apps.tv.launcherx`. Each line is checked from what Android prints; on a failure it stops, switches
  back on whatever it already switched off (the last first) and says so. The setting is saved only after all three
  worked. No other package is ever touched.
- **The undo, Switch the Google home back on:** `pm enable --user 0` for `launcherx`, then `setupwraith` (both are tried),
  and the setting clears once both worked. Undo Couch TV does this first and stops if it fails, so the TV is never left
  with no home.
- **The cost (#4):** the remote's voice button stops working. `com.google.android.katniss` takes the microphone (the green
  dot), logs `AccountIdMissing` and ends the session about 5 ms later, most likely because the assistant's account comes
  from the Google home (not yet confirmed by switching `launcherx` back on).
  The mic does not arrive as a key Couch TV could catch, so voice goes through the phone remote's search or Ask. Not a
  cost: the remote's YouTube button, which Couch TV handles itself (#3).
- **Another Chromecast:** the tested order, from dumbtv's cleanup to the Google home off, is in
  [CHROMECAST-GOOGLE-HOME-OFF.md](CHROMECAST-GOOGLE-HOME-OFF.md).
- **Merges:** upstream's `reenableStockHome()`, `setHomeEnabled()` and `POST /api/home` keep the family's guard lines.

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
