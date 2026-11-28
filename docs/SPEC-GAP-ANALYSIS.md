# couch-tv: Specification gap analysis and roadmap

Branch: `immich-backgrounds` (family build 0.13.18.1, `versionCode 3101`), compared with `main`. The owner's setup is option C: the on-TV app `dev.couchtv.ontv` on a Chromecast with Google TV, with no computer that stays on. Spec under review: `docs/PRODUCT_SPECIFICATION.md` (417 lines, read in full).

How to read this document. **Verified** means I read the code myself in this pass or a subsystem reader checked it and I re-checked it. **Inferred** means reasoning or external research that has not been checked on a device or server. No TV, Plex server or Immich server was contacted. The external research in section 4 (Plex forum threads, community projects, Plex version numbers) was gathered by a research agent and not re-checked by the reviewer; treat it as unverified until the Phase 0 spikes confirm it.

---

## 1. Executive summary

### What couch-tv already is

couch-tv is a working, multi-platform TV home that is already in use. It is not a greenfield launcher. Its parts:

- **One shared web home page**: `tv-home/web/`. `app.js` is 11,847 lines of ES5 with no framework, plus `i18n.js` with 17 languages and `app.css`.
- **Two Android hosts that each carry a copy of that page**:
  - `tv-home/android` (`app.couchtv.launcher`, options A and B)
  - `on-tv/android` (`dev.couchtv.ontv`, option C, the owner's app). Its `copyWeb` task is in `on-tv/android/app/build.gradle.kts:115-131`.
- **The same page served by the Python bridge** (`bridge/server.py`, option B) to Samsung, LG, Roku, VIDAA and other TVs.
- **A React phone remote**: `remote/`.

The spec's visual baseline is already largely built. The Night look has:

- full-screen photo scenes with a decode-before-fade crossfade
- the oversized glass/depth clock with the date
- a top-left profile switcher
- a Keep watching shelf with progress bars
- a floating 10-app dock with More apps
- hold-OK editing, OLED shift and idle-photo ambient
- glass effects with fallbacks, and rem scaling from 720p to 4K

The branch adds Immich album backgrounds, but they are wired to a single family:

- `Immich.kt:36` hardcodes `SERVER` to the owner's own Immich domain.
- There is one album and one key per TV.
- No photo metadata is read.

### The 5 most important conclusions

1. **Carry the spec work in `tv-home/web` plus `on-tv/android`. Do not rewrite.** The spec's Compose/Room/DataStore module map (§11.1) does not fit this repo. Spec §0 itself forbids rewriting to match it. New providers (Plex, a fuller Immich) become Kotlin objects in on-tv. They are exposed through the existing local `/api/*` server (`Server.kt`) and the `http://tvos.invalid/<kind>/<id>` image interception (`HomeActivity.kt:131-153`), so tokens never reach the page.
2. **Per-profile Plex Continue Watching does not exist for option C.** The only Plex code is `bridge/plex.py`, which serves option B only. It uses one `PLEX_TOKEN`, polls every 300 s, keeps one global `_state`, and builds ids as `plex-<ratingKey>` with no server scope. Option C's Keep watching (`Now.kt:307-336`) is device-local launch history tagged with `who`, plus Android Watch Next rows shared by the whole TV. Spec §2.5 and §5 forbid exactly that design. A small Kotlin Plex client is needed: one PIN-linked, server-scoped token per profile.
3. **Seamless "play as this Plex user" is not achievable with supported means (R2).**
   - No intent or URI picks the Plex Home user in `com.plexapp.android`.
   - Item deep links are unofficial and change between Plex versions.
   - The P0 baseline is native launch plus an explicit "Pick <Plex user> in Plex" sheet, with item deep links behind a version-allow-listed capability flag.
4. **Multiple households is blocked in three places**, and every one can be fixed incrementally:
   - the hardcoded Immich server
   - credentials kept in plain SharedPreferences with no Keystore anywhere (grep found none in either Android app)
   - no Household entity. One bridge, or one option C TV, is in effect one household.

   A local-first per-TV config with household/profile scoping, plus encrypted credentials, removes the blockers. A central admin service is not needed for the first multi-household release.
5. **Several spec requirements reverse deliberate, field-tested current behaviour.** Each needs an owner decision and a flag, not a silent change:
   - Settings gear in the dock and the moon sleep button at top right (spec §2.4)
   - Back commits a dock move (`app.js:6373`)
   - new apps pinned automatically (`detectNew`, `app.js:5501-5524`)
   - `followWho` following profile switches made elsewhere (`app.js:4669-4688`)
   - the accessibility Home watch and ADB self-link on Google TV (spec §0 and §13)

   On the owner's Chromecast the Home key depends on the watch build. Removing it would break the home.

### Spec assumptions that are wrong for this repo

| Spec assumption | Reality |
|---|---|
| "No actual repository … was inspected" (§0). The reference image is a mockup. | A mature implementation exists, with many matching elements: scene engine, glass clock, people switcher, shelf, dock, hold menu, idle photo. |
| A native Kotlin/Compose UI with modules for state holders (§11.1) | A WebView with an ES5 page. Native code serves data and images only. |
| Settings will be "moved" from the dock (§1.2) | They are in the dock today (`gearItem` at `app.js:5074`, `dockList`). The top right holds quick buttons (`renderQuick` at `app.js:4155`). |
| "Do not assume ADB" (§13) | On Google TV the reliable Home key today requires ADB, run either by `apply.sh` or by the app's own self-link (`Adb.kt`, `HomeKey.kt`). Spec §13 asks to avoid this, but no supported alternative exists on Google TV. |
| Watch Next research is pending (R8) | It is already in use (`WatchNext.kt`, `MainActivity.kt` around 1769-2060). Verified: it is not identity-correct. |
| Danish "if useful" | `da` is absent from `i18n.js` (17 languages). The new Immich/Backgrounds strings are hardcoded English. |
| A backend still has to be chosen (§10.1) | A Python aiohttp bridge exists (one household per process). `setup-app/` exists. The external hosted Couch TV Studio (`setup-app/couchtv_setup/studio.py`, `couchtv.joshuaseage.com`) already links TVs for designs. |

---

## 2. Current architecture

```text
             tv-home/web (shared home page, ES5, app.js 11.8k lines)
            /                  |                         \
 tv-home/android         on-tv/android                  bridge/server.py (Python)
 app.couchtv.launcher    dev.couchtv.ontv  <-- OWNER    serves page to Samsung/LG/Roku/
 option A/B              option C                       VIDAA/Philips/VIZIO/... (option B)
 - MainActivity WebView  - HomeActivity WebView          - one config.json + .env + data/
 - package receiver,     - NanoHTTPD Server.kt :5400       = one household
   banner cache,           (/api/*, /tv/config.js,       - plex.py (one token)
   CrashGuard            /immich, /ha, /setup)         - per-TV who/order/settings
 - FireWatch/KeyWatch    - Store.kt (prefs "couchtv"     - pairing_key (shared)
   accessibility,          + filesDir/data/*.json)
   WatchRepair           - Adb.kt self-link
 - apply.sh/undo.sh      - Immich.kt (branch)
                         - watch build type: WatchService
                                   |
                    remote/ (React PWA phone remote; same API shape
                    against bridge or on-tv Server.kt)
```

The page and its host talk through these seams (verified):

- `window.TVOS`: `apps()`, `launch()`, `openUrl()`, `watchNext()` and others (`HomeActivity.kt:114`, `MainActivity.kt:642`).
- `window.tv.{home,resume,pause,back}` (`app.js` around 10790-10812).
- Local `api()` calls such as `/api/people`, `/api/who`, `/api/continue?who=`, `/api/app-order`, `/api/settings` and `/api/immich*`.
- `COUCH_CONFIG`, injected through `/tv/config.js`. On-tv serves it without authentication (`Server.kt:47`).

**Which codebase should carry the spec work.** on-tv Kotlin should carry providers, credentials and the household and profile config. `tv-home/web` should carry the UI. The reasons:

- The owner runs option C, and all Immich work already sits there.
- The phone remote already talks to `Server.kt`.
- The tvos.invalid image proxy already keeps secrets native.

Bridge (option B) parity should follow the same JSON contract later, without blocking. Every web change must keep its `ON_TV`, `OFFLINE` and bridge branches, because Samsung, LG and the other web TVs run the same file. Pieces that exist only in `tv-home/android` should be ported to on-tv or shared through the existing `srcDir` pattern (`tv-home/android/shared`):

- the package-change receiver with its atomic `warmApps` swap
- `CrashGuard`
- the targeted `<queries>` approach

---

## 3. Section-by-section gap matrix

Status values: **Impl** (Implemented), **Partial**, **Missing**, **Incompat** (Incompatible: current behaviour contradicts the spec).

| Spec item | Status | Evidence | Notes |
|---|---|---|---|
| §0 Reuse existing architecture; no silent privileged deps | Partial | `Adb.kt:288-291` self-grants; `HomeKey.kt`; `tv-home/.../FireWatch.kt`, `WatchRepair.kt`; `on-tv/.../src/watch/AndroidManifest.xml` | Each is opt-in, after the setup read-back or a user press. Once consented, `WatchRepair` and `FireWatch.ensure` re-enable silently. Only the Play flavour shows `DisclosureActivity`. |
| §1.1 Immich as visual identity | Partial | `Immich.kt`, `app.js:1128-1135, 1588-1606` | One hardcoded server and one album per TV. Works only for the owner's family. |
| §1.1 Personal Plex Continue Watching | Missing (opt C) / Partial (opt B) | `bridge/plex.py:47-58, 174-187`; on-tv `Apps.kt:47` only | One token, one list. |
| §1.1 Independent histories/favourites/photos per member | Partial | `Now.kt:307` per-`who` history; `app-order.json` per TV | Only launch history is per person. The dock and photos are per TV. |
| §1.1 Multi-household | Missing | `Store.kt` has no household; `Immich.kt:36` | |
| §1.1 Settings out of dock | Incompat | `gearItem`/`toolItems`/`dockList` at `app.js:5074-5212` | |
| §1.2 Decision register | n/a | | Owner decisions, see section 8. |
| §2.1 16:9 scaling, safe areas | Impl | `app.css:49` `font-size:calc(100vw/120)`; `--safe-x/--safe-y` | No user overscan setting. |
| §2.1 Composition (profile TL, controls TR, date over clock, shelf, dock, location line) | Partial | `index.html` header/main; `drawClocks` at `app.js:1844` | The top right holds quick buttons, not ⓘ/⚙. There is no location/date line. |
| §2.1 Horizontal scroll, overflow | Impl / Partial | `scrollShelf` (`app.js:5783`); `fitDate` (2483); More apps | The dock does not scroll. Apps past 10 go behind More apps. |
| §2.2 Typeface, 12/24 h, locale, date config | Partial | Inter `@font-face`; `clock24()` at `app.js:1278`; `toLocaleDateString` | No date-format setting. `timeStr`/`shortDay` (`app.js` around 10451) hardcode English. |
| §2.2 Glass with fallback | Impl | `@supports not(backdrop-filter)` (`app.css` around 829); LIGHTER mode | |
| §2.2 Accent from photo | Missing | `extractPalette` exists for music artwork only (`app.js` around 2975) | |
| §2.2 Focus, 200–300 ms, reduced motion | Partial | `paintFocus` (5861); `@media (prefers-reduced-motion)` | The scene fade (1600 ms) ignores reduced motion. |
| §2.2 No hover/pointer | Impl | `cursor:none`; D-pad handlers (`app.js:9735+`) | |
| §2.2 OLED dim/shift | Impl | `updateOledShift` (`app.js:89-102`); idle ambient | |
| §2.3 Segmented switcher for 2–3 profiles | Partial | `isHead()` is `peopleCount() >= 3` (`app.js:4594`) | Three profiles switch to the avatar menu. |
| §2.3 Optional profile PIN | Missing | `Kids.kt` PIN only gates leaving kids mode | |
| §2.3 Cancel stale requests, clear old content | Missing | `pickWho` (4649); `refreshNow` preloads everyone into `data.showsBy`; `showsBy` saved to localStorage (`app.js:1292, 11796`) | No generation counter. Every profile's cards stay in memory **and on disk**, and offline every person gets the same Watch Next list (`app.js:9929`). |
| §2.3 No other household's profile exposed | n/a today | | A single household per TV makes this hold trivially. |
| §2.4 ⓘ + ⚙ top right; remove moon | Partial | `renderQuick` (`app.js:4155-4169`, moon = sleep) | The gear is in the dock (incompatible). The moon shows only when the `sleep` quick button is configured (`app.js:4125-4128`), so removing it is a configuration default. |
| §2.4 Settings overlay; Back restores exact focus | Partial | `openSettings` 6736 and `closeSettings` 6748 reload the page if anything changed | Focus comes back after the reload only for grid/shelf, within 20 min. |
| §2.4 Photo info overlay | Missing | | |
| §2.4 Pause rotation in metadata/dock edit | Partial | `nextScene` skips `zone==='settings'`; key-activity hold | Not paused during lift or the app menu. |
| §2.5 Cards: art, title, SxEy, progress | Partial | `renderShelf` (`app.js:4835`) | No remaining time. History items have `progress: null`. |
| §2.5 Server-derived resume, not device-local | Incompat | `Now.kt:307-336`; `bridge/store.py _keep` | The current core design is device-local. |
| §2.5 Next-up vs partial; movie vs episode | Missing | `kind` is only `continue`/`video`; `plex._item` has no next-up flag | |
| §2.5 Empty state, fallback art | Impl | `nothing_for`; `kwArtGone`/`ART_RETRY_MS` | |
| §2.5 Neutral loading on switch | Missing | Cached lists swap instantly | |
| §2.5 Extra Plex rows optional | Missing | | Optional. |
| §3.1 All Apps grid icon | Partial | `moreItem` (`app.js:5075`), ellipsis `ICONS.more` | The icon sets (`icon-sets.js`, `design-icons.js`) also map `more`. |
| §3.1 Long press menu, no launch | Partial | `okHeld` at keyup; `openAppMenu` (5276): Move/Hide/Uninstall/App info | No "Remove from dock". Hide removes the app from the home entirely. |
| §3.1 Move mode, Back cancels | Incompat | `goHome` `if (lift) { dropLift(); }` (`app.js:6373`) | Back saves the move. |
| §3.1 Explicit Edit Dock entry | Impl | Settings `appsRows` (around 8381); Menu key | A list in Settings, not an in-place edit mode. |
| §3.2 LEANBACK discovery, exclude self | Impl | `Tv.kt:69-87`; `HomeActivity.kt:341` | |
| §3.2 Sideloaded phone-app preference | Partial | `LAUNCHER_ONLY` hard list + saved order | No user toggle. |
| §3.2 Package visibility, no broad permission | Incompat (on-tv) / Impl (tv-home) | `on-tv/.../AndroidManifest.xml:16` `QUERY_ALL_PACKAGES`, plus a `<queries>` block (39-58) | on-tv already has `<queries>`. The fix is dropping the permission (after spike R4), not adding queries. |
| §3.2 Stable identity, banners, enabled | Partial | Package-only identity | |
| §3.2 Alphabetic library with pinned badge | Partial | `sortApps` (9835) ranks by order first | No pinned badge. |
| §3.2 Package change refresh | Partial (on-tv) / Impl (tv-home) | No receiver in on-tv; `MainActivity.kt:163-170` | |
| §3.2 No silent install; App info | Impl / Partial | `ACTION_DELETE` dialog; ADB installs only on a user trigger | |
| §3.2 Capacity 8–10 | Impl | `DOCK_APPS` (`app.js:437`, 1110); `Server.kt:327` `coerceIn(0,10)` | |
| §3.3 Order per profile with household/device layers | Missing | `app-order.json` (`Server.kt:322-327`); `tvhome.order.tv` (`app.js:5238`) | |
| §3.3 Resolve against installed apps | Impl | `Server.kt:505-529`; `arrangeItems` | |
| §3.3 New apps not auto-pinned | Incompat (Night look only) | `detectNew` (`app.js:5513-5523`, `if (!NIGHT) return;`) | Never for tucked apps. |
| §3.3 Inventory device-local | Impl | `Tv.installed()` | |
| §4.1 Profile as app identity with links | Partial | `Store.kt:57-58` `{id,name}`, default "Person 1/2"; `bridge/config.py clean_people` | No `linkedAccountRefs`. |
| §4.1 Household/Device entities + precedence | Missing | `docs/CONFIG.md` "Which wins" (around 1017) is two levels | |
| §4.1 Permission intersection | Missing | | |
| §4.2 (1) Authorised profile + PIN | Partial | `POST /api/who` (`Server.kt:243`), kids-only PIN | |
| §4.2 (2–5) Generation, cancel, clear, scoped cache | Missing | `Now.who` plain var | |
| §4.2 (6) Per-profile dock restore | Missing | | |
| §4.2 (7) Account-aware launch or stated limitation | Incompat (bridge) / Partial (on-tv) | Native launch only on on-tv. The bridge auto-taps "Who's watching" after every deep-link play when `tv.can_read_media` (`server.py:1207, 1856-1890, 5588`), falling back to the person's name when no `app_profiles` is set | **On by default, not opt-in.** This is the clearest spec §0 conflict in the repo. on-tv has none. |
| §4.2 Persist per device; never switch all devices | Impl (on-tv) / Partial (bridge) | `Store.kt:139-140`; `store.save_who(tv_id=None)` sets all TVs | `followWho` follows the phone on the same TV. That is fine for option C, but on option B it follows the shared state. |
| §4.2 Together = real identity | Incompat (bridge) | `config.RESERVED_WHO` "both/together" pools history | |
| §4.3 Per-profile Link/Relink/Unlink, no passwords | Partial | `Immich.kt:128-165`, `immich.html:113` | Per TV, not per profile. The Immich password crosses the LAN over HTTP. Unlink does not revoke remotely. |
| §4.3 Guest restricted photos/history | Missing | `guest` flag only affects taste (`config.py:191`) | |
| §5.1 A/B different Plex feeds | Missing | `plex.py` single `_state`; `docs/CONFIG.md:897-900` | |
| §5.2 Supported auth, least privilege | Partial | Token kept on the bridge only; no PIN flow; usually the admin token | |
| §5.2 Provider abstraction, server-scoped ids | Partial | `plex._item` normaliser; id `plex-<ratingKey>` | |
| §5.2 Fetch on switch/return, 30–60 s, profile cache | Partial | `POLL_S = 300` | |
| §5.3 Native launch fallback, explicit UX | Partial | `apps.py:53-56` `deeplink:"app"`; `open_plex_card` (`server.py:4430`) | No UX that states the limitation. |
| §5.4 Acceptance (leak-free, revoked → reconnect) | Partial | `tests/test_plex_keep_watching.py`; last-good list | No reconnect UI. |
| §6 YouTube as an ordinary app | Partial | `Now.kt:298` `NOT_KEPT` includes youtube (on-tv OK) | Bridge: per-person YouTube lists from media sessions plus results-page matching (`docs/CONFIG.md:141-158`). The spec forbids this. |
| §6 Watch Next identity-correct only | Partial | `WatchNext.kt`; `Now.kt:331-332` excluded for kids; `Adb.kt:281-292` self-grants `READ_TV_LISTINGS` | Shown to every adult profile. Readable only because of the ADB self-grant, so Watch Next also depends on ADB. |
| §7.1 Configurable instance URL | Incompat | `Immich.kt:36` | |
| §7.1 Scoped read-only credentials | Partial | `Immich.kt:49` `album.read, asset.read, asset.view`; pasted key not checked (153-165) | The album limit is enforced only on the TV. |
| §7.1 One or more albums, household/profile scope | Partial | Single `K_ALBUM` | |
| §7.1 Test connection, empty album | Impl | `useKey()` probe; `imChoose` message | |
| §7.1 Dedup, shuffle, repeat avoidance | Partial | `distinct()` (218); a fresh shuffle of 60 per load | Capped at 500 (`MAX_PHOTOS`). |
| §7.1 Periodic refresh | Impl | `REFRESH_MS` 30 min | |
| §7.1 Secure key storage | Partial | Plain prefs; `allowBackup=false` | No Keystore. |
| §7.1 TLS, no silent cleartext | Partial | HTTPS outbound, `instanceFollowRedirects=false`; manifest `usesCleartextTraffic="true"` (line 66) | |
| §7.2 Previews not originals | Impl | `thumbnail?size=preview` | |
| §7.2 Bounded cache, atomic, decode check | Partial | 300 files LRU (`Immich.kt:306-310`) | No byte cap, no decode check, a shared `.tmp` name. |
| §7.2 Prefetch next | Impl (page) | `readyScene`/`PRE_READY_MS` | |
| §7.2 Aspect-aware crop, portrait handling | Missing (Immich) | `app.css:338` `object-fit:cover` only; `Photos.kt` (photos sent from a phone) already fixes EXIF orientation with `ExifInterface` | Reuse the `Photos.kt` orientation handling for Immich. |
| §7.2 500–1000 ms fade, 60 s rotation | Partial | 1600 ms fade (`app.css:335`); default 20 s, configurable | |
| §7.2 Offline fallback, revocation purge | Partial | Cold cache plus offline probably leaves the background black (inferred). 403/404 keeps old photos. When Immich is on it replaces `SCENE_LIB` entirely (`app.js:1126-1129`), built-in scenes included. | The built-in scenes, the Bing daily scene and `Photos.kt` photos exist but are not used as a fallback. |
| §7.3 Metadata model + home line | Missing | `forPage()` exports ids only | |
| §7.3 Photo Information panel, Hide, Favorite | Missing | | |
| §7.4 Memories, palette, depth clock | Partial | Built-in scenes have a depth clock (fg masks). Immich scenes `fg:false`. | Future. |
| §7.5 Acceptance (isolated caches, exact asset in panel) | Missing | Cache keyed by asset id only | |
| §8 Explicit state machine | Partial | `zone` string + flags; `goHome` (6350) central Back | |
| §8 Ambient: inactivity, wake without launch | Impl | idle-photo (`app.js:532-565`); smart idle | |
| §8 Cinema / Media browser | Missing | | Optional. |
| §8 Return from apps keeps photo/focus | Partial | `tv.resume()`; `immichCheck()` → `restart()` reload after 4 h | |
| §8 Respect screensaver/power policy | Partial | The screensaver quick button rewrites the timeout; `apply.sh` disables ambient | |
| §9 Categories | Partial | `PRIMARY` (`app.js:6588`): phone, picture, backgrounds, remote, thistv, more | No Plex, Household or Diagnostics sections. People were removed from the TV (comment around 6585). |
| §9 Scope labels, separate resets | Missing | `resetSettings` (around 9170) | |
| §10.1 Optional self-hosted admin | Partial | The bridge is per household. Studio is external. | |
| §10.2 Enrollment, revocable device credential | Partial | Bridge `/api/pair/start` hands out the shared key; Studio per-TV link token (`AccountLink.kt`) | |
| §10.3 Versioned config, ETag, last-known-good | Partial | Settings `updated` stamp; `config.save_tvs` non-atomic (`config.py:849-855`) | |
| §10.3 Reassignment clears data | Missing | | |
| §11.1 UI free of HTTP/credentials | Impl (largely) | The page sees only `/api` and tvos.invalid | Providers are monolithic (`Immich.kt`). |
| §11.1 Typed results | Missing | `ImmichError(msg,status)` | |
| §11.2 Entities | Partial | Profile ≈ `people[]`; Device ≈ `this-tv`/`tvs[]` | No Household, IntegrationLink, PhotoSource or DockPreference. |
| §11.2 Separate secure credential store | Missing | Token in the same `couchtv` prefs as settings | |
| §11.3 Capability model | Missing | `Apps.kt`/`apps.py` `deeplink` field is the seed | |
| §12 No server/credentials in source/APK | Incompat | `Immich.kt:36` household domain | Not a secret, but it identifies the household. |
| §12 Cleartext | Incompat | Both manifests `usesCleartextTraffic=true` | Needed for LAN and loopback today. |
| §12 Redaction | Partial | Bridge access log off; no central filter; `plex.picture_url` puts the bridge `PAIRING_KEY` in URLs as `&key=` (`plex.py:204-211`) | Not a Plex token, but still a credential in a URL. |
| §12 Stolen device / LAN exposure | Missing | Credentials in plain prefs. `/tv/config.js` is served without auth (`Server.kt:47-48`) and exposes the Immich album name, every photo id and the signature through `Immich.forPage()` (`Store.kt:83-84`, `Immich.kt:82-88`) | Per-route auth of `/api/immich/*` and `/immich/api/*` is not yet traced (`Server.kt:72` `authed`); see spike 0.8. |
| §12 Guests can't browse private photos | Missing | Photos shown regardless of `who` | |
| §12 Integrations never block launcher | Impl | `forPage()` null → built-in scenes; `refreshNow` wraps jobs | |
| §12 Lifecycle, memory | Partial | on-tv `onTrimMemory`; no `onRenderProcessGone` | |
| §12 No broad services/wake locks | Incompat (justified) | on-tv `BridgeService` foreground + `WAKE_LOCK` | Needed for the phone remote server. |
| §12 No analytics | Impl | None found | |
| §13 HOME intent + recovery; never disable stock home | Impl | `.HomeAlias` disabled by default; `HomeRole.kt`; `apply.sh` never-off list; `docs/UNINSTALL.md` | |
| §13 No ADB/root assumption | Incompat (Google TV) | `HomeKey.kt`, `Adb.kt` | Plain Android TV 10+ works through `ROLE_HOME`. |
| §13 Supported APIs, no interception | Incompat (by design) | `FireWatch`/`WatchService` accessibility | |
| §13 Real-hardware validation | Partial | `docs/TV-COMPATIBILITY.md`; manual scripts | No R5-style evidence matrix. |
| §13 Accessibility labels | Partial | About 24 aria attributes; focus is a CSS class | TalkBack users get very little (inferred). |
| §13 Danish, no hardcoded strings | Missing / Partial | No `da`; English Backgrounds strings | |
| §14 R1–R10 spikes | Partial | Desk research done for R1, R2, R3, R7 and R8 (section 4) | No device evidence yet. |
| §15 Roadmap | n/a | | See section 6. |
| §15 Phase 3 Home Assistant overlay | Impl (already) | HA cards, doorbell, Smart home tile, Matter (`app.js:1114`, `bridge/smarthome.py`, `bridge/matter.py`) | Already exists, ahead of the spec. The Smart home tile takes a dock place, which touches §3 and the "keep controls off home" rule. |
| §16 Performance budgets (2 s warm home, no main-thread network/decoding, multi-hour soak) | Missing | No measurements recorded | Covered by spike 0.7 and the R3 soak. |
| §16 Automated tests | Partial | 313 entries in `tests/`; 40 on-tv test files; `ImmichTest.kt` parsing only | CI runs on-tv `testDebugUnitTest` (`build.yml:82`), the builds, and `tests/test_release_apks.py` and `test_release_script.py` (`build.yml:99-101`). Most of `tests/` is not gated. |
| §16 Release gates | Partial | `.github/workflows/build.yml` | The tv-home JUnit and `tests/` suites are not gated. |
| §17 Open decisions | n/a | | See section 8. |
| §18 Definition of done | n/a | | This document covers items (1)–(4). |

---

## 4. Research findings on the unresolved technical questions

### R1: Per-profile Plex resume feed

**Verdict:** feasible with community-documented (not formally contracted) plex.tv APIs. Plex's watch state is per user, and `/hubs/continueWatching` answers for the token owner. **Confidence: medium. Nothing has been run against a real server.**

Evidence:

- python-plexapi `myplex.py`: PIN login, `api/home/users/{id}/switch?pin=` and `api/v2/resources` per-server `accessToken`.
- Plex developer docs (`developer.plex.tv/pms`) and the forum post "Authenticating with Plex" (609370): PIN flow, `X-Plex-Client-Identifier`, and `GET api/v2/user` to check a token.
- JWT 7-day tokens: one forum report says the media server does not accept them yet (unverified).
- The music-assistant PR #6513 reports that shared and Home users must use the per-server `accessToken`.

In the repo: `bridge/plex.py` is the normaliser to port. on-tv has nothing.

**Recommended approach.** Add an on-tv `Plex.kt` with one link per profile:

1. Use a non-strong PIN (`POST plex.tv/api/v2/pins`). Show the code and a QR code of `plex.tv/link/?pin=…`, and poll about once a second.
2. Send `X-Plex-Product: Couch TV` and a random per-install `X-Plex-Client-Identifier`.
3. Call `api/v2/resources?includeHttps=1&includeRelay=1`, then keep only `{serverId, serverToken, connections, plexUserTitle}`, encrypted with Keystore AES-GCM.
4. Fetch in this order: `/hubs/continueWatching`, then `/hubs/home/continueWatching`, then `/library/onDeck`.
5. Use ids of the form `plex:<machineId>:<ratingKey>`. Refresh on profile switch, on `tv.resume`, and every 60 s while home is visible. Tag each request with the profile generation.

Managed Home users: couch-tv must not collect Plex user PINs (AGENTS.md: never ask for streaming passwords; spec §4.3). Prefer each person linking their own Plex account through the PIN/link flow. A managed user without their own account is an open question for spike 0.2: if the only route is `switch?pin=` typed into couch-tv, leave managed users unsupported in v1. Other households use their own Plex accounts as shared friends, not Plex Home members.

**Fallback UX:**

- 401: "Plex sign-in ended. Link again", with the shelf hidden.
- Unreachable server: that profile's last list, marked stale.
- Never show anyone else's cards.

**Device tests required:**

1. Two identities return different lists (curl with each server token).
2. PIN lifetime, and the device appears under Authorized Devices.
3. Token reach: owner, Home member, managed user and friend. Is the owner's resources token the same as the account token?
4. Managed-user switch with and without a PIN.
5. Revocation latency.
6. JWT acceptance on the owner's server version.
7. Which hub endpoint works (500s are reported on `/items`).
8. Cross-device progress update; plex.direct HTTPS from the Chromecast.
9. A→B→A switching under a slow proxy.

### R2: Native playback handoff

**Verdict:** an item handoff is possible only unofficially and is version-fragile. Choosing the Plex Home user from outside is **not possible** by any known route. **Confidence: medium.**

Evidence (community reports):

- `devmesh-git/seerrtv` #15 and v0.34.1 on Plex 2026.20 on a Chromecast with Google TV: `plex://libraries/{machineId}/unmatched/%2Flibrary%2Fmetadata%2F{ratingKey}` opens the details page. `plex://server://…` stops on Plex's home screen. `START_PLAYBACK` is ignored.
- `Frostoman/plex-androidtv-widget`: `plex://watch/video?uri=…` plays on 2026.19 and newer, but needs Plex warm (about 13 s) first.
- Plex forum 943129: Companion `playMedia` and port 32500 are broken on 2026.16–18.
- Plex forum 943380: Watch Next publishing is broken since 2026.17.
- No user-selection intent found anywhere. A `dumpsys` on the device is still required.

In the repo: `bridge/apps.py:53-56` has `deeplink: "app"`, and `bridge/DEEPLINKS.md` has no Plex row.

**Recommended approach.**

- **P0:** native launch. If the expected Plex user cannot be verified, which is always the case, show a sheet: "Plex plays as whoever is signed in to Plex. Choose <Plex user title>." Buttons: Open in Plex, Cancel. A per-device "don't ask again" is allowed, but it must never be labelled verified.
- **Later, `supportsItemDeepLink`:** first the details-page link, which lets the user see the profile before pressing Resume, then `watch/video`, then a plain launch. Use it only for Plex `versionCode`s on an allow-list. Launch the way `WatchNext.open` does (`setPackage` plus a resolve check).
- After a return, re-read the feed. If the item advanced for a different linked profile, note "That played as <other user>".
- **Never** inject tokens into the Plex app, and never automate Plex's Switch User screen.

**Device tests required:**

- `dumpsys package com.plexapp.android` intent filters.
- Each URI form, cold and warm, for a movie, a show and an episode.
- `/status/sessions` User element during playback.
- `viewOffset`/`viewCount` per user after stopping, including the deliberate mismatch case (Plex on B, link meant for A).
- Back/Home returns to `HomeActivity`.
- A launch from inside the app (background-activity-start limits).

### R7/R8: YouTube accounts and Watch Next

**Verdict:**

- YouTube: no supported history or Continue Watching API, and no external account switch.
- Watch Next: readable by a third-party launcher only for rows marked `searchable=1`. Rows carry no account or profile column, so they are **not** identity-correct for launcher profiles.

**Confidence: high for YouTube, medium for Watch Next.** The TvProvider behaviour was read from AOSP source, not re-tested, and on-tv reads Watch Next only through an ADB-granted `READ_TV_LISTINGS` (`Adb.kt:281-292`).

Evidence:

- YouTube Data API revision history: `HL`/`WL` empty since 15 Sep 2016; removed fully 9 Sep 2020.
- Data Portability API (`dataportability.myactivity.youtube`): verification required, region-limited, no playback positions.
- AOSP TvProvider manifest: `READ_TV_LISTINGS` is dangerous; `ACCESS_ALL_EPG_DATA` is signature|privileged.
- `TvProvider.createSqlParams`: `package_name=? OR searchable=?`, and a custom selection is refused.
- `TvContractCompat.WatchNextPrograms` has no account column.
- Engage SDK is publish-only.

In the repo: `Now.kt:298` (YouTube not kept on on-tv), `Now.kt:331-332` (Watch Next is "the whole TV's", left out for kids), and the bridge YouTube results-page matching (`docs/CONFIG.md:141-158`).

**Recommended approach.**

- YouTube and the other streaming apps are plain dock tiles, with capability `supportsResumeFeed=false`.
- Watch Next becomes an optional, off-by-default shelf labelled "On this TV". Show it only in a household or Together context, never mixed into a named person's Plex shelf.
- Plex is the only personal resume provider in v1.
- Do not port the bridge's uiautomator "Who's watching" auto-tap into on-tv. On the bridge it is **on by default** today; no opt-in exists. Put it behind an explicit off-by-default flag and document it as outside the spec (roadmap 2.12).

**Device tests required:**

- On the Chromecast, per-package counts of `watch_next_program` and `searchable` rows.
- Netflix rows switching profile A→B.
- A comparison with Google TV's own row.
- A control query without the permission.
- YouTube with two accounts: confirm nothing picks the account.

### R3: Immich

**Verdict:** officially supported. Scoped API keys exist, and every route declares its permission (`x-immich-permission`). The branch uses a correct minimal scope set but has storage, revocation and race bugs. **Confidence: medium.**

Evidence from the Immich OpenAPI spec, compared at `main` (3.4.0-rc.0) and the v2.0.0, v1.132.0 and v1.118.0 tags:

- Permissions per route:

  | Route | Permission |
  |---|---|
  | `GET /albums` and `/albums/{id}` | `album.read` |
  | `POST /search/metadata` and `GET /assets/{id}` | `asset.read` |
  | `GET /assets/{id}/thumbnail` (`thumbnail`, `preview` or `fullsize`) | `asset.view` |
  | originals | `asset.download` |
  | `PUT/PATCH /assets/{id}` | `asset.update` |
  | `GET /people` | `person.read` |

- `ExifResponseDto` has `city`, `state`, `country`, `dateTimeOriginal`, `timeZone`, `make`, `model`, `lensModel`, `orientation` and `exifImageWidth`/`exifImageHeight`.
- `MetadataSearchDto` `albumIds`, `type` and `page` are deprecated at v3.2.0 in favour of `filter` plus `cursor`.
- Shared-link `key=`/`slug=` query parameters are accepted on the album, search and thumbnail routes.
- The comment at `Immich.kt:205` ("Immich 2 lists no assets") is inaccurate for v2.0.0.

Bugs verified in the branch code:

1. **Refresh/choose race.** `refreshSoon` captures the old album id, so a background refresh can overwrite a newly chosen album's ids (`Immich.kt:234-251`).
2. **Cache bypass.** The cache-hit path returns before the membership and sign-in checks (`Immich.kt:274-280`).
3. **Revocation not handled.**
   - A 401 drops the token but keeps the cache.
   - A 403 or 404 keeps the old ids and photos for good.
4. **Old keys pile up.** Re-login never deletes the previous "Couch TV" key.
5. **Pasted keys are not checked.** A key with "all" scope is accepted.
6. **Search shape.** It uses the deprecated `albumIds`/`page` fields and is capped at 500.
7. **Shared temp file.** Concurrent fetches of the same id share one `.tmp` file.
8. **Cleartext password.** The password is POSTed over LAN HTTP (`immich.html:113`).
9. **No offline fallback.** With a cold cache and no network, the background is probably black (inferred from `watchImage`/`showScene`).
10. **No metadata.** None is fetched or shown.

**Recommended approach.**

- **Access model:** a dedicated non-admin Immich user per household, or per profile, with the approved albums shared to it. Alternative: a per-album shared link with `allowDownload=false`, which needs a device test. **Retire the email/password login.** It conflicts with spec §4.3 and sends the password over LAN HTTP. Use a pasted scoped API key or a shared link. If a login flow is kept, it must go to Immich over HTTPS from the phone, never through the TV's HTTP page.
- **Configuration:** `PhotoSource{instanceUrl, albumIds[], scope, credentialRef}`.
- **Credentials:** Keystore encryption.
  - Check a pasted key with `GET /api-keys/me`, if a scoped key may call it.
  - Delete the previous key on re-login.
  - Treat 401/403/404 as revocation: purge, then fall back to the built-in scenes immediately.
  - Add a 14-day TTL on cached photos.
- **Concurrency:** one lock or a generation for refresh and choose.
- **Search:** version-aware, with `withExif=true` and full paging.
- **Cache:** a byte cap plus a decode check.
- **Rendering:** portraits contained over a blurred copy.
- **Metadata:** a `PhotoMeta` line and an ⓘ panel bound to the scene on screen.

**Device tests required:**

- `GET /server/version` on the owner's server.
- Allowed and denied scope cases: thumbnail `fullsize` (redirect?), original (403), favorite (403).
- **Fetch a thumbnail of an asset in no album with the scoped key.** A 200 confirms that the album limit is client-side only.
- Shared-link path, with `showMetadata` on and off.
- EXIF orientation 6 portrait.
- The three revocation cases on the Chromecast.
- Cold-cache offline start.
- The race repro.
- A 4 h soak with a 500-photo album, recording PSS and cache size.

---

## 5. Recommended architecture changes (incremental)

### 5.1 Data model: an evolution of the current Store and config

Today the store is `Store.people()`, which is `[{id,name}]` plus kids info. Alongside it sit `who`, `app-order.json {order,line}`, `home-settings.json`, the prefs `immich_*` and `immich-photos.json`. The proposal adds one versioned file, `filesDir/data/household.json`. Credentials move to a separate encrypted store and are referenced only by `credentialRef`.

```json
{
  "schema": 2,
  "revision": 7,
  "household": { "id": "hh-home", "name": "Home",
    "photo_source": { "provider": "immich", "instance": "https://photo.example",
                      "album_ids": ["a1"], "credential_ref": "cred:immich:hh" },
    "defaults": { "dock": ["com.plexapp.android", "com.google.android.youtube.tv"],
                  "scene_seconds": 60, "photo_meta_line": true } },
  "device": { "id": "this-tv", "name": "Living room", "last_profile": "person-1",
              "overrides": { "album_ids": ["a1"] } },
  "profiles": [
    { "id": "person-1", "name": "Person 1", "colour": "#…", "kid": false, "guest": false,
      "pin_hash": null,
      "links": { "plex": { "server_id": "<machineId>", "user_title": "Person 1",
                           "credential_ref": "cred:plex:person-1",
                           "caps": { "resume_feed": true, "item_deeplink": false,
                                     "verified_handoff": false } } },
      "photo_source": null,
      "dock": { "order": ["com.plexapp.android"], "line": 6 } },
    { "id": "guest", "name": "Guest", "guest": true,
      "photo_source": { "inherit": false, "album_ids": [] } }
  ]
}
```

Design points:

- `people[]` stays the public projection: `{id,name,colour,kid,guest}` in `publicConfig()` and `/api/people`. That keeps the phone remote, `kids.js` and the bridge unchanged.
- `links` and `credential_ref` never leave native code.

### 5.2 Inheritance resolver

Add a pure Kotlin `Effective.kt` with a JVM unit test. The order is built-in, then household, then profile, then the device override for each profile, for appearance and dock keys.

Permissions use intersection:

- A device `album_ids` override must be a subset of the household or profile `album_ids`.
- `guest` forces `photo_source` to the guest's own value (default: the built-in scenes) and hides the personal shelf.

The resolver returns a plain JSON "effective config" for the current `who`. The web page reads it as today's `CFG`, so `app.js` gains no resolver logic.

### 5.3 Profile session generation and cache isolation

- **Native side:**
  - `Now.who` becomes `Session(who, gen)`. `POST /api/who` increments `gen`.
  - `/api/continue` and the new `/api/plex/*` endpoints stamp their answers with `gen`.
  - Provider caches are keyed by `who + instance/server + credentialHash`. That covers `cacheDir/immich/<instanceHash>/<credHash>/<assetId>` and `Plex.state[who]`.
- **Page side (`app.js`):**
  - Add a `WHO_GEN` counter in `pickWho` and in `followWho`.
  - `refreshNow` stops prefetching every person's list. It fetches only the current `who`, clears `data.showsBy` for other people on a switch, and shows the existing empty or neutral shelf state until an answer with the matching generation arrives.
  - Drop answers whose `who` or `gen` does not match.
- **Background photos per profile:**
  - When the effective `photo_source` changes on a switch, rebuild `SCENE_LIB` in place: `buildScenes()` plus `showScene(0)`.
  - Do not use `restart()`. The 4 h `immichCheck` reload should become an in-place rebuild too, to stop resetting focus.

### 5.4 Credential storage

- **on-tv:** a `Secrets.kt` behind the existing `AccountLink.Kv` style interface.
  - An AES-256-GCM key in `AndroidKeyStore` (supported on minSdk 23), wrapping values in a separate `secrets` prefs file.
  - Migrate `immich_token` on first run. Optionally migrate the Studio account link.
  - Leave `filesDir/adb/key.pk8` alone in Phase 1. Losing it would force a new "Allow USB debugging?" prompt on every TV.
  - If the Keystore fails (seen on some OEM TVs), stop reading or writing secrets and require a relink. Never fall back to plaintext silently.
- **bridge:** keep `.env`.
  - Use `PLEX_TOKEN_<personid>`, plus the legacy `PLEX_TOKEN` mapped through `plex.who`.
  - Add a `logging.Filter` that redacts `X-Plex-Token`, `x-api-key`, `key=` and `token=`.

### 5.5 Provider capability model

Add one `Capabilities` record per provider and link, next to `Apps.kt`'s existing `deeplink` field:

- `resumeFeed`
- `artwork`
- `nativeLaunch`
- `itemDeepLink` (versionCode allow-list)
- `verifiedHandoff` (always false for now)
- `photoRead`
- `photoWrite`

`/api/continue` items carry `capability` and `source`. The page decides from those whether to show the "Pick your Plex user" sheet or a direct launch. Unknown means unsupported.

### 5.6 Migration from current config

1. On the first run of the new version, build `household.json` from what exists today:
   - `Store.people()` becomes the profiles.
   - `who` becomes `device.last_profile`.
   - `app-order.json` becomes `household.defaults.dock` and is also copied to each profile's `dock`.
   - Immich prefs become `household.photo_source`. `SERVER` becomes the instance value, and the constant is removed.
2. Keep `app-order.json` written as the device's **resolved** order for the current `who`. Then `Tv.tvLaunchables()` (`Tv.kt:74-80`), the phone's Arrange apps and `/api/app-order` keep working unchanged.
3. Keep `tvhome.order.tv` in localStorage as a cache, keyed `tvhome.order.tv.<who>`, with a fallback to the old key.
4. Bridge: no forced change. It reads the same shape later, when option B parity is done.

### 5.7 Keep local-first

These stay on the TV and never go to any central service:

- installed-app inventory
- viewing history
- Plex and Immich tokens
- photo cache
- last profile
- kids PIN hashes

### 5.8 Central admin (spec §10): reuse, don't build yet

A first multi-household release can be "setup per TV" with no server:

- The Immich instance and keys are linked per household on that household's TV through the existing phone QR page (`Immich.Phone`).
- Plex is linked per profile through a PIN on that TV.

Reuse candidates, if central admin is wanted later:

- The **pairing code pattern** in `Auth.kt` (6 digits, rate-limited, hashed tokens) and `/api/pair/start` on the bridge, upgraded to issue a per-device revocable credential instead of the shared `pairing_key`.
- The **bridge** as a per-household config host. It already serves multi-TV state through `?tv=`.
- **setup-app** for first install.

It would serve only non-secret `household.json` revisions (`schema` and `revision` are already in the sketch above). Studio (`studio.py`) is externally owned. Do not extend it with profile or credential data without an explicit decision.

---

## 6. Prioritised, repository-specific roadmap

### Phase 0: spikes and ADRs (no product code)

| # | Goal | Files / modules | Reuse | Tests / evidence | Acceptance | Size | Deps |
|---|---|---|---|---|---|---|---|
| 0.1 | R3 Immich evidence on the owner's server | `docs/adr/` new; sanitised notes | branch `Immich.kt` | Section 4 R3 device tests | Version known; scope matrix recorded; out-of-album thumbnail result | S | Owner's yes |
| 0.2 | R1 Plex identities (curl, computer only) | `docs/adr/plex-identity.md` | `bridge/plex.py` | R1 tests 1–7 | Two distinct feeds; token reach recorded | M | Test server or accounts |
| 0.3 | R2 Plex handoff on the Chromecast | ADR | `WatchNext.open` pattern | R2 tests | Recorded server-side user per URI form | M | 0.2, device yes |
| 0.4 | ADRs: identity boundary, config scope, credential storage (Keystore), cleartext policy, fork vs upstream | `docs/adr/*.md` | sections 5.1–5.4 here | n/a | Owner signs off on the defaults in section 8 | S | none |
| 0.5 | Baseline CI | `.github/workflows/build.yml` | tv-home JUnit; a `tests/` runner for the Immich and people JS | Add `tv-home ... testDebugUnitTest`; run `tests/*.js` that need no Playwright | Green on `main` and the branch | S | none |
| 0.6 | R4 package visibility and R10 long press across remotes | ADR | `Tv.kt`, `okHeld` | Install/uninstall/disable tests with `QUERY_ALL_PACKAGES` removed; long press and the Menu-key fallback on the Chromecast remote and a phone remote | Manifest requirements recorded; no-long-press path confirmed | S | device yes |
| 0.7 | R5 default-launcher reliability and §16 performance baseline on the Chromecast | ADR + measurements | `HomeKey.kt`, `HomeRole.kt`, watch build | Home, reboot, wake, app update, recovery to stock; warm-start time to usable home; 4 h soak (PSS, cache) | Evidence matrix recorded | S | device yes |
| 0.8 | Audit LAN auth on every `Server.kt` route (`/tv/config.js`, `/api/immich/*`, `/immich/api/*`) | ADR | `Auth.kt` | Unauthenticated curl from another LAN host for each route | List of routes that leak or change state without the pairing token | S | none |

### Phase 1: P0 (in the owner's priority order)

| # | Goal | Files / modules | Reuse | Tests to add | Acceptance check | Size | Deps |
|---|---|---|---|---|---|---|---|
| 1.1 | **Immich hardening**: configurable instance, Keystore, revocation, race fix | `Immich.kt` (remove `SERVER`, add instance pref and lock/generation, purge on 401/403/404, delete old key, scope check of pasted key, byte cap, per-request tmp, decode check), new `Secrets.kt`, `HomeActivity.kt` (refresh on revocation), `immich.html` (instance field) | `Immich.Phone`, tvos.invalid intercept | `ImmichTest`: fake-HTTP revocation, race, eviction by bytes and count, migration of `immich_token` | A server change needs no rebuild; **an upgrade migrates the current `SERVER` into the instance setting before first use, so the owner's TV keeps its backgrounds**; revoking a key shows the built-in scenes on the next refresh; no plaintext token in prefs | M | 0.1, 0.4 |
| 1.2 | **Immich metadata and display**: `withExif`, cursor paging, more than 500, repeat avoidance, portrait blur-backdrop, fallback to built-in when the cache is cold | `Immich.kt` (`PhotoMeta`, version-aware search), `Store.publicConfig` (ids plus a minimal meta: city, country, date, w/h), `app.js` (`immichScenes`, `buildScenes`, the `.scene` contained-plus-blur variant, the location/date line near `fitDate`, an in-place rebuild instead of `restart()`), `app.css` | scene engine (`readyScene`/`swapScene`) | Fake-DOM test for the meta line (no dangling separator) and the portrait class; JUnit for meta mapping | Portrait not cropped; line omits missing parts; offline cold start shows built-in scenes | M | 1.1 |
| 1.3 | **Photo Information panel (ⓘ) + Next + Hide locally** | `app.js` (new zone `photoinfo` in `goHome`/`paintFocus`, paused rotation), `index.html`, `i18n.js`; `Server.kt` `POST /api/immich/hide` (local deny-list) | settings overlay framework, `phoneScene` | Browser test: the panel shows the id of the **current** scene, not the pre-readied one; Back restores focus | Spec §7.3 and §7.5 "exact displayed asset" | M | 1.2, decision D2 |
| 1.4 | **Plex provider on on-tv (per profile)** | new `Plex.kt` (PIN link, resources, server token, hubs fallback chain, normaliser ported from `bridge/plex.py`, art via `tvos.invalid/plex/<id>`), `Server.kt` (`/api/plex/link`, `/api/plex/status`, `/api/plex/unlink`), `Now.continueItems` (Plex for linked profiles, history only as a fallback), `KeepMerge.kt`; phone page for the PIN QR (`on-tv/web/plex.html`, modelled on `immich.html`) | `bridge/plex.py`, `KeepMerge`, `WatchNext.art` disk cache | JUnit with a fake server: two tokens give two lists; 401 gives a relink state; ids are server-scoped; `/api/continue` shape unchanged | Two linked profiles show different correct shelves on the Chromecast. **Behaviour change:** decide (D11) whether a linked person's shelf keeps Netflix/Stan/other launch-history cards next to Plex, or Plex only | L | 0.2, 1.5, 1.1 (`Secrets.kt`) |
| 1.5 | **Profile session isolation** | `Now.kt` (`Session(who,gen)`), `Server.kt` (`gen` in answers), `app.js` (`WHO_GEN` in `pickWho`/`followWho`/`refreshNow`; fetch only the current `who`; neutral state on a switch; per-profile background rebuild) | `pickWho`, `kidSync` | Browser test A→B→A with a delayed fake `/api/continue`: B never shows A's cards; kids tests still pass | Spec §5.4 bullet 2. **Behaviour change:** fetching only the current `who` breaks the per-person `shows` the page hands back to the phone surfaces (`app.js:10981`) and the offline fill from Watch Next (`app.js:9929`); keep a per-person endpoint for the phone and stop persisting `showsBy` to localStorage | M | none (can precede 1.4) |
| 1.6 | **Plex launch UX (honest handoff)** | `app.js` `activate` shelf branch (6450-6466): Plex item opens a sheet; `Tv.kt` launch; capability flags | `openAppMenu` sheet styles | Browser test: a Plex card never launches without the sheet unless "don't ask" is set; label is never "verified" | Spec §5.3 | S | 1.4, 0.3 |
| 1.7 | **Household/profile model and migration** | new `Household.kt`, `Effective.kt` (resolver), `Store.kt` migration; `publicConfig()` projects the effective config | `Store.writeJson` atomic writes | JUnit for the resolver (precedence and intersection) and for migrating an existing install's prefs and files | An upgrade keeps people, who, dock and Immich unchanged on the owner's TV | M | 0.4 |
| 1.8 | **Per-profile dock** | `Server.kt` `appOrder()`/`POST /api/app-order` read/write `profiles[who].dock` and also write the resolved `app-order.json`; `app.js` `persistOrder`/`bridgeOrder` key by `who` | `arrangeItems`, `appsRows` | Test: switching profile changes the dock; Fire TV LAUNCHER-only tiles survive; the phone's Arrange apps edits the current profile's dock | §3.3. **Behaviour change:** `app-order.json` and the phone's Arrange apps now edit the current person's dock, not the TV's; say so in the phone UI | M | 1.7, decision D4 |
| 1.9 | **Dock interaction fixes** (behind `home.dock_classic` to keep the old behaviour) | `app.js`: snapshot `data.order` at `startMove`, Back restores it (6373, 6399, 6420); "Remove from dock" in `openAppMenu`; `detectNew` stops auto-pinning (5516-5522) unless configured; All Apps grid icon in `icon-sets.js` and `design-icons.js` | hold detection | Update `tests/test_app_edit_browser.mjs` and `test_hold_menu_browser.mjs` | §3.1 table passes | S | decision D3 |
| 1.10 | **Settings to top right** (flagged, Night look first) | `app.js` `gearItem`/`toolItems`/`dockList` (5074-5212), `renderQuick` (4155), focus up/right paths (around 6118), `CouchDesign.startIndex` and `design.js` | quick-button row | Focus-path tests; designs still render | §2.4 baseline, reversible | M | decision D3 |
| 1.11 | **Danish and i18n of the Backgrounds/Plex strings** | `i18n.js` `da` block; `app.js:7235-7348` strings through `t()`; `timeStr`/`shortDay` (around 10451) | `LANGS` | i18n key-coverage test | A Danish TV shows Danish | S | none |
| 1.12 | **Docs and recovery** | `on-tv/README.md` (Immich and Plex sections, undo), `docs/CONFIG.md` | n/a | `scripts/privacy-scan.sh` | Spec §16 "setup and recovery steps" | S | 1.1–1.8 |

**Phase 1 status (branch spec-phase1, not yet tried on the Chromecast):**

- **1.1 Done.** The Immich address is typed on the phone page (https, or http only for a private IP, with a warning). The key is sealed in `Secrets.kt` (AndroidKeyStore AES-GCM); if the key store fails, the TV asks to sign in again and never keeps plain text, and a key store that fails only once keeps the sealed key for the next run. 401 forgets the key; 403, 404 or 400 on the album drops the photos and the cache. A generation under one lock stops a late refresh from writing over a newer change. Also: byte and count caps on the cache, a temp file per fetch, a decode check, the scope check on a pasted key, and deleting the old key on an email sign-in. The old built-in address stays only inside `Immich.migrate()`, so the owner's TV keeps its backgrounds on upgrade.
- **1.2 Partly.** Done: `withExif`, paging up to 2000 photos, meta in `COUCH_CONFIG.immich.meta`, the place and date line (`photo_meta_line`), portraits shown whole over a blur, and the built-in scenes when the cache is cold. A fresh pick after 4 h rebuilds in place. A new album or sig still reloads the page with `restart()`, and there is no persisted repeat history yet (Phase 2.1).
- **1.3 Done.** The ⓘ panel follows the photo on screen and has Next photo and Hide from this TV (`POST /api/immich/hide`, a deny-list on the TV only). Rotation pauses while the panel is open.
- **1.4 Partly.** `Plex.kt` handles the PIN link (code plus a QR of plex.tv/link in Home settings, More, Plex; no separate phone page), one server per person, the hub fallback chain, ids scoped to the server, art through `tvos.invalid/plex/<id>`, relink on 401 and stale on offline. Remote plain-http connections are never used. D11: Plex first, then the person's other history. The row is capped at 10, with 3 places kept for history when Plex has more. Spike 0.2 and a real plex.tv account test are still to do.
- **1.5 Done.** `Session(who, gen)`. `who` and `gen` are on `/api/who` and `/api/continue`. The page keeps only the current person's list and drops stale answers. Other people's lists are fetched only for a design widget, kept in memory only. This applies on every platform, as planned.
- **1.6 Done.** The "pick your Plex user" sheet (Open Plex, Don't ask again). It never says verified.
- **1.7 Partly.** `household.json` is built from the old settings on first run. `Effective.kt` resolves it (layers for looks, intersection for photos, guest). The old files stay in charge. `publicConfig().effective` is sent, but the page does not read it yet.
- **1.8 Partly.** One dock per person, seeded from the TV's order. `?who=` and `who` work on `/api/app-order`, and `app-order.json` is the current person's resolved dock. The phone remote's Arrange apps edits the current person's dock, but its screen does not say so yet.
- **1.9 Partly.** Behind `home.dock_classic`: Back cancels a move, no auto-pin, Remove from dock, and an All apps tile with the four-squares icon. The icon sets (`icon-sets.js`, `design-icons.js`) still draw their own More apps glyph.
- **1.10 Done** for the Night look with no Studio design: the gear and ⓘ sit at the top right, and the sleep timer moves to Home settings, This TV. A design keeps its gear tile.
- **1.11 Done** for Danish (and the new strings are also in Chinese, French, Polish, Arabic, Romanian and Korean). Czech, Spanish (and so Mexican Spanish), Italian, German, Turkish, Dutch, Serbian, Hebrew and Portuguese still fall back to English for the new Backgrounds, Plex and dock strings.
- **1.12 Done.** on-tv/README.md covers Immich, Plex per person, the pick sheet, the dock per person and Danish. docs/CONFIG.md covers `dock_classic`, `photo_meta_line` and `da`. `scripts/privacy-scan.sh` runs under Git Bash: in the working tree it finds only example private addresses (in tests, docs and the phone page's hint) and one false "home folder" match on `api/home/users`. gitleaks is not installed here.

### Phase 2: P1

| # | Goal | Files | Size | Deps |
|---|---|---|---|---|
| 2.1 | Multiple albums per source, dedup `instance:asset`, persisted recent history (about 50), optional sequential order | `Immich.kt`, `app.js` | M | 1.2 |
| 2.2 | Guest policy: guest photo source, no personal shelf, no face names or GPS | `Effective.kt`, `app.js` | S | 1.7 |
| 2.3 | Optional adult profile PIN, reusing the `Kids.kt` hashing (documented as weak, like kids mode) | `Kids.kt`/`Server.kt`/`app.js` `pickWho` | S | 1.5 |
| 2.4 | Segmented switcher for exactly 3 profiles | `isHead()` (`app.js:4594`) | S | none |
| 2.5 | Plex item deep link (details page) behind a versionCode allow-list | `Plex.kt`, `Apps.kt` | S | 0.3 |
| 2.6 | Watch Next as an opt-in "On this TV" shelf, household context only | `Now.kt`, `app.js` | S | 1.5 |
| 2.7 | Package-change receiver + atomic app cache in on-tv; targeted `<queries>` in the play flavour | port from `MainActivity.kt:163-170, 1747-1754` | M | none |
| 2.8 | Settings scopes (profile/household/device labels), separate resets, About & diagnostics (provider health without secrets) | `app.js` settings rows, `Server.kt` | M | 1.7 |
| 2.9 | Bridge parity (option B): `PLEX_TOKEN_<id>`, server-scoped ids, `logging.Filter`, `household.json` reader | `bridge/plex.py`, `config.py`, `server.py:3919, 4430-4515`, `tests/test_plex_keep_watching.py` | M | 1.4 contract |
| 2.10 | Ambient tuning: 60 s rotation, 800 ms fade with a reduced-motion opt-out, photo accent. **Gate behind `ON_TV` or a setting**: changing the defaults would reach every bridge-served platform | `app.css:335`, `swapScene` timers (2443-2470) | S | none |
| 2.11 | Network security config: user-CA for a private Immich; restrict cleartext where possible. **Feasibility caveat:** `network_security_config` can only list named domains, not private IP ranges, so "cleartext only for LAN" is not expressible. Plain-HTTP Home Assistant, local Plex and bridge URLs typed as IPs would break. Needs an ADR first; may end as "HTTPS-only for Immich and Plex in app code" instead | `res/xml/network_security_config.xml`, `Immich.kt`, `Plex.kt` | M (after ADR) | 0.4 |
| 2.12 | Bridge "Who's watching" auto-tap behind an explicit off-by-default flag (spec §0) | `bridge/server.py:1207, 1856-1890, 5588`, `docs/CONFIG.md` | S | decision D12 |

### Phase 3: P2

| # | Goal | Size |
|---|---|---|
| 3.1 | Central admin: non-secret `household.json` revisions served by the bridge or a small service, with per-device revocable credentials from the `Auth.kt` pairing pattern | L |
| 3.2 | Cinema/Media browser with Plex libraries | L |
| 3.3 | Depth clock for Immich photos (on-device mask), memories/on-this-day, Immich Favorite with a separate `asset.update` key | L |
| 3.4 | Formal state machine refactor of `zone`/flags (only with test coverage first) | L |
| 3.5 | Custom Plex player | L (defer) |

---

## 7. Existing functionality at risk

| Feature | How spec changes could affect it | Mitigation |
|---|---|---|
| Samsung, LG, Roku, VIDAA, Philips, VIZIO, Panasonic and TiVo homes (served by the bridge from the same `tv-home/web`) | Changes to `app.js` for settings placement, the dock or `who` logic land on every platform | Gate on-tv-only paths with `ON_TV` as Immich does (`app.js:1128`). Keep new features behind flags. Run the bridge-mode browser tests in CI. |
| Option B bridge users | Changes to the `/api/continue`, `/api/app-order` and `/api/who` shapes; Plex id format; `both` pseudo-profile | Keep the response shapes and add fields only. Keep legacy `PLEX_TOKEN` + `plex.who`. Change the id prefix with a compatibility check in `h_continue_open`/`h_continue_hide` (`server.py:4451, 4478`) and `app.js` (around 5401). |
| Phone remote (`remote/`) | Per-profile dock; profile PIN; `publicConfig` shape | Server keeps writing the resolved `app-order.json`. The phone edits the current profile. `people[]` projection unchanged. |
| Kids mode (`kids.js`, `Kids.kt`, `bridge/kids.py`) | Rework of `pickWho`/`followWho`; generation counter; guest/PIN additions | Leave `kidSync()` and the PIN hash format untouched. Run the existing kids tests in CI. Kids profiles keep the Watch Next exclusion (`Now.kt:331-332`). |
| Home watch services (FireWatch, WatchService, WatchRepair, HomeKey) | Spec §0/§13 pressure to remove the accessibility and ADB dependencies | **Do not remove them.** Document them as an opt-in platform capability. They are the only working route on the owner's Google TV. Do not touch `fire_watch.xml` or the `apply.sh` never-off list. |
| ADB self-link key (`filesDir/adb/key.pk8`) | Credential migration to the Keystore | Leave it out of Phase 1. Moving it forces a new "Allow USB debugging?" prompt. |
| In-app updates (`Update.kt`, `UpdateRules.REPO=KasperHonore/couch-tv`) | Signing or `versionCode` changes; schema migration failures after an update | Keep the family key and `100×upstream + n` codes (`build.gradle.kts:13-17`). Migrations must be idempotent and keep the old files until success. |
| Fork vs upstream release flow (`scripts/release-fork.sh`, `.gitleaks.toml`) | A growing fork diff makes merging upstream painful. The household domain in source. | Remove `SERVER` from source in 1.1. Keep fork-only code in on-tv files and `ON_TV`-gated blocks. Offer the generic pieces (Immich provider, Plex per profile, i18n `da`) upstream. |
| Focus and "wake without launching" | New zones (`photoinfo`) and a moved gear change the keydown order | Add zones through `goHome`/`paintFocus` only. Keep the keydown order (screen off, ambient, welcome, kids, idlePhoto, typing). |
| Immich home reloads | Moving to in-place rebuilds or per-profile sources | Keep the `immichCheck` signature stable. Test against reload loops on every `tv.resume`. |
| Low-end TVs (Fire TV Cube, 1 GB TCL) | Blur backdrop, accent extraction, bigger previews | Respect LIGHTER/`LOW_END` and `html.still`. Do the 4 h soak (R3) before turning features on by default. |
| Studio designs (`design.js`, icon sets) | All Apps icon and gear relocation | Update `ICON_SETS`/`SET_CONCEPT` together. Check `CouchDesign.startIndex`. |
| Source-regex tests in `tests/` | Renames break them silently (not in CI) | Add them to CI in 0.5 before any refactor. |

---

## 8. Decisions needed from the owner

Only costly or security-sensitive decisions are listed.

| # | Decision | Why it matters | Recommended default |
|---|---|---|---|
| D1 | **Immich access model per household**: dedicated non-admin user with shared albums, an album shared link, or the owner's own account key | The scoped key can still read every asset that user owns, because the album limit is TV-side only (inferred; test 0.1 confirms) | A dedicated non-admin Immich user per household, with only the approved albums shared to it, linked by a pasted scoped API key. Retire the email/password login. |
| D2 | **Photo metadata on home and in the ⓘ panel**: show location/date? People names? Immich Favorite writes? | Privacy on shared hardware; writes need a broader key | Location and date line on, coordinates never; no face names; no writes (read-only key). |
| D3 | **Adopt the spec's UI reversals**: settings to top right, moon removed, Back cancels a move, no auto-pin of new apps, All Apps icon | They change field-tested defaults on every platform that shares the page | Adopt them on the owner's build behind `home.dock_classic=false`. Keep upstream defaults unchanged until proven. |
| D4 | **Dock scope**: per profile with a household default, or per device | It touches the phone remote, the bridge and the migration | Per profile on each TV, seeded from the current per-TV order. No cross-device sync in v1. |
| D5 | **Plex handoff**: is the manual "pick your Plex user" sheet acceptable for release? | Seamless switching is not achievable with supported means (R2) | Yes: manual sheet for P0; details-page deep link later behind an allow-list. |
| D6 | **Plex accounts for other households**: shared friends vs Plex Home members; PINs on every Home member | A Home member's token can switch to any member without a PIN | Other households as shared friends with their own accounts; PIN on every Home member, the admin above all. couch-tv never asks for a Plex PIN; managed users without their own account are unsupported in v1 unless spike 0.2 finds a route that doesn't. |
| D11 | **What a Plex-linked person's Keep watching shows**: Plex only, or Plex plus device-local Netflix/Stan launch history | Spec §2.5 says server-derived only; today history cards are the whole shelf on option C | Plex first, then this person's own launch-history cards labelled as app shortcuts (no progress bar), so nothing disappears silently. |
| D12 | **Bridge "Who's watching" auto-tap** (on by default today) | Unofficial account switching, which spec §0 forbids | Keep it for existing option B users who rely on it, but off by default for new configs, and documented. |
| D7 | **Credential storage and relink on failure** | Keystore failures on some OEMs would force a relink | Keystore AES-GCM; on failure, relink, never plaintext. ADB key left as is for now. |
| D8 | **Accessibility watch and ADB self-link on Google TV stay as documented opt-in dependencies** (a deliberate exception to spec §0/§13) | Without them the Chromecast's Home key opens Google's home | Keep them, disclosed and opt-in; record the exception in an ADR. |
| D9 | **Central admin in the first multi-household release?** | Cost, and a new trust boundary | No. Link each household on its own TV; revisit when there are more than 3 to 4 households. Do not put profile or credential data into the external Studio service. |
| D10 | **Upstream or fork**: offer the Immich provider, per-profile Plex and Danish upstream (Seagey/couch-tv), or keep them fork-only | Merge cost, update channel (`UpdateRules.REPO`), signing | Make the household domain configurable (1.1), then offer the generic pieces upstream; keep the family signing key and update channel separate. |