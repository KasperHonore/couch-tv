# Personal Android TV Launcher — Product & Technical Specification

**Status:** Proposed working specification / repository handoff  
**Audience:** Maintainers, coding agents, designers and testers  
**Scope:** Evolution of an existing Android TV launcher, not a replacement operating system

## 0. Instructions for the coding agent

Read this specification alongside the existing repository. Inspect the current architecture, dependencies, screens, navigation, settings, authentication, persistence, integrations, build configuration and tests before making changes. Reuse working code and established conventions; do not rewrite the application simply to match a proposed technology in this document. Identify what already exists, what is missing, and what conflicts with the spec. Produce a phased implementation plan with concrete files/modules and validation steps. Preserve existing behavior unless a requirement explicitly supersedes it. Implement incrementally, with tests and migration paths. Do not claim integration support without verifying it on the relevant service and TV client. Do not introduce unofficial account switching, credential extraction, accessibility automation, or privileged permissions as silent dependencies.

The supplied reference image is the visual starting point: a full-screen mountain photograph, huge depth-layered clock, date above the clock, profile switcher in the upper left, controls in the upper right, Continue Watching cards near the bottom, and a floating application dock. This specification changes the content sources and controls while retaining that visual hierarchy. Previous conversation mockups were illustrative, not screenshots of a working implementation. No actual repository, devices, server credentials, or API responses were inspected when preparing this specification.

## 1. Product vision

Build a calm, premium, photography-first Android TV home experience for privately managed televisions across multiple households. It should feel like a combination of a personal digital photo frame, a modern TV launcher and a personalized Plex front door. It should show memories when idle and entertainment when in use. It should not become a widget-heavy dashboard, advertising platform or generic streaming recommendation feed.

### 1.1 Objectives

- Make Immich photographs the central visual identity of the launcher.
- Present personal Plex Continue Watching content based on the selected launcher profile.
- Allow different household members to have independent viewing histories, favorite applications and photo preferences.
- Allow the same software to run on several TVs across several households, with independent access boundaries and device-specific configuration.
- Make app discovery, pinning, rearranging and launching intuitive with a standard TV remote.
- Preserve a responsive, usable launcher even if Immich, Plex or a management server is unavailable.
- Keep settings out of the entertainment dock; avoid advertising and sponsored content.

### 1.2 Decision register

| Item | Status |
|---|---|
| Immich albums as wallpaper source; Plex as primary media integration | Core user direction |
| Multiple profiles, including two individuals in the owner's household; multi-household/device deployment | Core user direction |
| Move settings from dock to top right | User-preferred design; adopt as baseline |
| Reorder dock and add installed apps | Core user direction |
| Replace ellipsis with All Apps grid icon; support long-press editing | Recommended baseline, not explicitly approved |
| Photo information button next to Settings | Recommended baseline, not explicitly approved |
| Optional Together profile | Proposed; not required for first release |
| Ambient/Cinema modes, depth clock, photo actions, smart-home integration | Proposed enhancements; phased below |
| Central administration service and pairing | Proposed architecture, not a confirmed deployment choice |
| Plex native app account switching; YouTube account automation | Research gates, not confirmed capabilities |

## 2. Home screen and visual design

### 2.1 Layout

Target a 16:9 TV display with responsive scaling for 720p, 1080p and 4K; respect safe areas, overscan, accessibility and readable viewing distance. Do not use fixed pixel values tied to a single resolution. Starting composition:

```text
┌──────────────────────────────────────────────────────────────┐
│ [ Person 1 | Person 2 ]                       [ ⓘ ] [ ⚙ ]  │
│                       Saturday, 28 November                 │
│                              15:39                           │
│                    IMMICH FULL-SCREEN PHOTO                  │
│                                                              │
│ Continue watching                                           │
│ [ artwork / title / progress ] [ ... ] [ ... ]               │
│                                                              │
│      [ Plex ][ YouTube ][ ... ][ ... ][ All Apps ▦ ]         │
│ Location · capture date                                      │
└──────────────────────────────────────────────────────────────┘
```

The illustration is a hierarchy, not exact geometry. Keep the upper/middle photo area clear; reserve enough room for a readable clock and avoid crowding the lower third. Support horizontal scrolling of media cards and dock overflow if needed. The reference has an oversized clock, soft rounded cards and a translucent dock; retain these design cues. Use adaptive contrast and scrims rather than permanent heavy dark overlays. Do not allow long titles, localization or a large app count to obscure the main photograph.

### 2.2 Design tokens and motion

- Use a consistent sans-serif typeface (Inter is a suggestion; use existing project font if suitable). Thin clock numerals, medium-weight card titles, subdued metadata. Support 12/24-hour formats, device locale, time zone and configurable date display.
- Glass-style dock and cards with subtle borders, restrained shadows and rounded corners. Use blur only when supported and performant; fallback to translucent or opaque surfaces.
- Extract a restrained accent color from photographs optionally; never sacrifice contrast. Plex branding may use its amber accent, but avoid making every element yellow.
- Focus: clearly distinguish the active TV remote target via a high-contrast outline, modest scale or elevation. Target approximately 200–300 ms transitions as a starting point; respect reduced-motion settings. Focus movement must not cause layout jumps.
- Never rely on hover, touch, color alone, or a visible mouse pointer. Design for ten-foot viewing distance. Prefer large hit/focus areas and short text labels.
- Optional OLED protections: dim idle elements, periodically shift static elements subtly, and respect device screensaver/sleep settings; do not promise prevention of burn-in.

### 2.3 Top-left profile switcher

Use a compact segmented selector when there are two or three profiles; consider an avatar/menu picker for more profiles. Display the current profile clearly. Provide directional navigation, selected state and optional profile PIN. Do not automatically expose a profile belonging to another household. Changing the launcher profile must immediately update the visible identity, cancel stale requests, and replace or clear previous user's personal content before displaying new content. PIN protection for the launcher is not equivalent to restricting external apps or Android system access.

### 2.4 Top-right controls

Baseline proposal: Photo Information (ⓘ) and Settings (gear). Remove the original moon/night button and any duplicated settings shortcut from the dock. If the owner prefers an even cleaner design, support a setting to hide Photo Information or show it through a contextual action. Do not add status icons unless they communicate actionable information. Network/service failures belong in unobtrusive status messages or settings, not permanent visual noise.

Settings opens a right-side translucent overlay or accessible full-screen settings page as needed. Back closes it and restores the exact previous focus. Photo information opens an overlay without changing the background photo. Pause photo rotation while inspecting metadata or editing the dock.

### 2.5 Continue Watching shelf

- Use landscape thumbnails or Plex artwork, title, episode/season when applicable, remaining time and a progress indicator where available.
- Prefer one compact row with 2–3 cards visible in the starting composition; scroll to additional entries. Card art should be cached; provide a neutral fallback for missing artwork.
- Use the selected Plex user's actual server-derived resume state; do not fabricate data from device-local viewing events.
- Show next episodes as next-to-watch, not as partially watched. Distinguish movie versus episode and avoid displaying meaningless progress for unwatched items.
- Hide shelf or show a concise empty state when there is nothing to resume; avoid generic promotional filler. During profile changes, show a neutral loading state, never another user's cards.
- Additional Plex rows (recently added, favorites, libraries) are optional below the main screen or in a dedicated media view. Do not compromise the calm home composition.

## 3. Application dock and library

### 3.1 Interaction model

Inspired by the previously discussed Apple TV long-press editing and Google TV app discovery/reordering patterns. These are design references, not requirements to reproduce either platform exactly. Prefer a final **All Apps** grid icon (four squares) instead of ambiguous ellipsis. Normal press on an application launches it; long press opens a contextual menu. The last dock tile remains a fixed entry to the full library and is not itself an installed app.

| Input | Behavior |
|---|---|
| D-pad left/right | Move between dock tiles or cards |
| D-pad up/down | Move predictably between screen regions |
| Select on app | Launch installed app |
| Long press on app | Context menu: Move, Remove from dock, optionally App info |
| Select All Apps | Open installed application library |
| Select Edit Dock | Enter explicit reordering mode |
| Left/right in move mode | Change selected app position, with visible insertion/focus feedback |
| Select/Done | Commit move |
| Back | Cancel current uncommitted move or close overlay, restore focus |

Provide an explicit Edit Dock entry in All Apps or Settings so editing never depends solely on long press (some remotes do not reliably expose it). Long-press handling must not also trigger app launch. Keep focus stable after moving/removing an item. Define behavior for Back during editing; suggested: cancel pending move, preserve previously committed changes.

### 3.2 Installed apps and pinning

Discover installed TV-launchable apps through Android PackageManager and relevant launcher intent categories (including LEANBACK_LAUNCHER). Optionally expose compatible sideloaded phone apps via a separate preference; do not treat arbitrary installed services as launchable apps. Verify package visibility rules for target SDK, manifest queries and distribution policy before adding broad permissions. Use stable app identity (package and launch component when necessary), localized labels, icon/banner assets and enabled status. Exclude the launcher itself by default.

All Apps lists installed launchable apps in a predictable grid with alphabetic sorting and an indication of pinned state. Support Pin to dock, Unpin and Edit Dock. Newly installed apps appear in the library after a package change or refresh; removed/disabled apps are gracefully handled. Unpinning never uninstalls an application. Optionally provide a separate link to Android App info or the installed app store; do not implement silent installation or uninstallation. Suggested dock capacity: 8–10 visible favorites plus All Apps, configurable or scrollable based on display and usability. No forced app recommendations.

### 3.3 Sync and device differences

Store desired favorite order per profile with optional household default/device override. Resolve desired entries against the actual installed apps on that device. Missing apps should not crash, silently change other devices' favorites, or display an unusable normal launch tile. Decide whether to retain missing entries in settings as unavailable or omit them from the dock while preserving preference. New apps are not automatically pinned unless configured. Installed-app inventory is device-local by default.

## 4. Profiles, households and devices

### 4.1 Model and inheritance

A launcher profile is an application-level identity, not automatically an Android user, Google account, Plex Home user, or YouTube account. External identities are explicit links with independent authentication and capabilities.

```text
Deployment / configuration service (optional initially)
 ├─ Household A
 │   ├─ Profile A1 (owner)
 │   ├─ Profile A2 (fiancée)
 │   ├─ Optional shared profile (Together)
 │   ├─ Living-room TV
 │   └─ Bedroom TV
 └─ Household B
     ├─ Its own authorized profiles
     └─ Its own TV devices
```

Global defaults define common design and integration types. Household configuration defines permitted profiles, shared photo sources and server access. Profile configuration defines personal media identity, albums, preferences and dock ordering. Device configuration defines local app availability, screen settings and approved overrides. Suggested precedence for overridable settings: built-in defaults → global → household → profile → device-specific profile override. For permissions use intersection/explicit grants, not last-write-wins. Security policies and household boundaries cannot be overridden by local appearance settings.

### 4.2 Switching workflow

1. User selects a household-authorized profile; validate PIN if configured.
2. Increment a profile/session generation and cancel previous data loads.
3. Clear old profile's media, sensitive photo data and transient UI state.
4. Resolve effective settings, photo source and linked Plex credentials for the selected identity.
5. Load profile-scoped cache and refresh asynchronously. Ignore responses from earlier generations.
6. Restore permitted dock preferences and display current integration status.
7. When launching external apps, use only verified supported account-aware methods; otherwise communicate the limitation and allow native account selection.

Persist last selected profile per device where permitted; optional startup picker and guest mode. Never switch profiles on all devices just because one TV changed its active local profile. Shared profiles are optional and must map to a real separate service identity if independent history is expected. A launcher label alone does not create shared Plex or YouTube history.

### 4.3 Identity linking UX

Settings → Profiles & accounts → selected profile → service. Show connection status, linked display identity, server availability and capabilities. Provide Link, Relink and Unlink actions. Use service-supported sign-in/device authorization where available. Do not ask users to paste their primary passwords into the launcher. Unlinking revokes/deletes locally stored authorization as applicable, clears affected caches and stops fetching; clarify whether remote revocation is available. Linking Plex does not link YouTube or Immich. A guest profile should have a restricted photo source and no access to private media history by default.

## 5. Plex integration

### 5.1 Required outcome

Given profiles A and B linked to different Plex identities, the launcher must show the correct Continue Watching list for each, including after switching back, app restart, and viewing on other clients. The same linked identity on two devices should reflect server-side history after refresh. Do not combine personal histories unless a distinct shared identity is deliberately configured.

### 5.2 Authentication and data

Investigate supported Plex sign-in/device authorization and Plex Home membership. Plex Home provides managed users and account switching within Plex; community PlexAPI implementations demonstrate user-specific tokens, but this does not establish a stable official third-party contract for every endpoint. Verify token acquisition, permissions, revocation, PIN handling, managed versus full accounts and server access against the target versions. Avoid keeping an administrator token on every TV; provision least-privileged user-specific access where possible. Treat tokens as credentials and never log them or embed them in screenshots or public URLs.

Define a provider abstraction for authentication, server selection, resume feed, metadata, artwork and playback handoff. Confirm exact API endpoints and response schemas in a technical spike rather than hardcoding assumptions from this document. Normalize server identity, media ID, title, series/episode metadata, duration, resume offset, artwork, updated time and playable status. IDs must be scoped to the server. Handle deleted media, multiple libraries, inaccessible servers, missing durations and multiple servers. For multiple servers, define ordering and deduplication policy explicitly; start with one selected server per profile if simpler.

Fetch on profile switch, home return, application resume and periodically while visible using bounded refresh intervals. Suggested initial cache freshness 30–60 seconds while actively on home, configurable after testing. Avoid polling during playback/ambient mode unnecessarily. Cache only profile-scoped data; stale data may be shown with appropriate indication if permitted. Compute progress from offset/duration, clamp to valid range, and format remaining time using device locale. Treat server resume feed as authoritative for inclusion and ordering unless an explicit product rule changes it.

### 5.3 Critical playback identity problem

Retrieving a user's resume feed and forcing the official Plex Android TV app to play as that same user are separate problems. The prior discussion did not establish a supported external account-switching API or a user-aware deep-link contract. Do not represent this as solved.

Investigate supported Android TV Plex launch/deep-link options on the actual installed app version. Test media ID routing, resume position, server selection, user selection, login state and return to launcher. Verify which account receives playback progress and completion on the server, not just what appears on the TV. Never pass bearer tokens via untrusted intents or use undocumented credential injection.

| Strategy | Decision |
|---|---|
| Native Plex app launch with native profile selection | Safe initial fallback; may require manual switching |
| Verified supported account-aware deep link/handoff | Preferred if available and reliable |
| Custom player with authenticated Plex playback/reporting | Separate high-complexity project; defer until justified |

If account matching cannot be verified or enforced, make this explicit in UX. An unmatched or unknown native app identity must not be presented as seamless playback. A prompt such as “Open Plex and select your Plex profile” is preferable to silently recording progress against another user. If direct item handoff is unsupported, launch Plex normally. Do not assume an external profile prompt guarantees identity alignment. A custom player would need separate research into direct play, transcoding, codecs, DRM where applicable, subtitles, HDR/Dolby Vision, surround audio, seeking, playback reporting, remote streaming and device compatibility.

### 5.4 Plex acceptance criteria

- Two linked identities return demonstrably different correct resume feeds from a real test server.
- Switching rapidly A → B → A never leaks A's cards into B's screen, including during slow responses and offline operation.
- Resume data updates after playback on a separate device and after returning to the launcher.
- Native handoff tests record actual server-side user and resume position. If unsupported, fallback is documented and UI makes limitation clear.
- Expired or revoked authorization results in reconnect UI and no credential leakage. No crash on missing art, deleted item, server outage or empty list.

## 6. YouTube and other streaming apps

YouTube supports its own TV account selection, but the earlier research found no supported public API for personal watch history or external control of the native TV app's active account. Google account sign-in alone does not provide access to Continue Watching. Treat YouTube as an ordinary launchable app in v1; do not show invented YouTube viewing history or claim that a launcher profile switch changes its account. Netflix, Disney+, Prime Video and other apps likewise own their in-app profiles unless verified platform-specific integrations exist.

Research Android TV Watch Next / TV Provider access and whether the target launcher can read published data from other apps under the actual permissions and OS version. Verify whether data is scoped to Android/system accounts or app identities; do not infer it maps to launcher profiles. App publication varies, and access by an ordinary third-party launcher is not guaranteed. Only integrate verified, permissioned, profile-correct sources. Unsupported data should be absent, not approximated through notification scraping or private APIs. Keep provider interfaces capability-based so future integrations can be added without changing core profile design.

## 7. Immich photography integration

### 7.1 Album configuration and access

Use the user's Immich instance as the photo source. Configure instance URL, authentication and allowed albums at household/profile level; devices may override among authorized albums only. Prefer dedicated accounts or scoped credentials with access only to approved albums. Verify the installed Immich version's authentication, API-key scopes, shared-album permissions, metadata access and write endpoints. Do not distribute the owner's unrestricted API key across households. Read-only photo access is the baseline. API keys and tokens must be stored securely and excluded from exported settings/logs. Never disable TLS validation by default; support private-network deployments through documented secure setup.

Album selector supports one or more albums, previews if permitted, empty album handling and a test connection. Define behavior for duplicates across albums (deduplicate by asset ID scoped to instance). Choose a default shuffle strategy with recent-photo repeat avoidance; optional sequential order. Persist current slideshow position or recent history locally if useful. Refresh album contents periodically and after settings changes, not for every rendered frame. Restrict private content before it reaches the device wherever possible.

### 7.2 Image pipeline

- Fetch suitable image previews/thumbnails rather than full-resolution originals by default; select sizes based on target display and API support.
- Cache a bounded number/size of approved images on disk; prefetch next images asynchronously. Use atomic writes, validate decode, and evict old entries. Avoid unbounded memory consumption on 4K TVs.
- Render full-bleed with aspect-aware crop. Provide fit/contain and configurable crop modes. For portrait images, propose paired portraits or a blurred backdrop with fitted photograph rather than extreme cropping.
- Respect orientation and color handling; avoid distortion. Smart cropping/face-aware composition is optional and requires verified metadata or local analysis. Do not upload personal photos to external inference services by default.
- Gentle crossfade (suggested 500–1000 ms) between photographs, no visible flash. Suggested configurable rotation 60 seconds, independent of idle timeout. Defer rotation while panels are open or the UI would become confusing.
- If server is offline, retain only authorized cached images or local fallback wallpaper. After album access is revoked, remove associated cached items when revocation is known. Offline revocation cannot be guaranteed until reconnect; define cache TTL and device revocation expectations accordingly.

### 7.3 Photo metadata

Map available metadata into an internal model: asset ID, capture date/time and timezone if known, city/region/country, album name(s), description, camera make/model, lens, dimensions, orientation, optional favorites/tags/memory attribution and recognized-person information only when available and explicitly enabled. Exact Immich fields/endpoints vary by version and permissions. Do not invent a location or timestamp. Prefer capture date over upload date; display date only if time zone is ambiguous or format appropriately. Use available reverse-geocoded fields rather than exposing precise coordinates on home by default. If photo belongs to several albums, show the selected source album or a list in the detail panel.

Home shows subtle location and capture date near the lower edge, configurable off; omit unavailable fields without dangling separators. Photo Information panel shows thumbnail/current image, location, capture date, source album, camera and optional description. Actions: Next photo, Hide from this launcher, optionally Favorite. Local hide is distinct from modifying or deleting Immich content. Any Immich write action requires separate authorization and clear wording, with confirmation when destructive. Do not expose face names or exact GPS coordinates in guest mode by default. Pause rotation while panel is open.

### 7.4 Optional photography enhancements

Memories/on-this-day, seasonal albums, time-of-day schedules, adaptive color palette, day/night brightness, portrait pairs, face-aware crop, and foreground segmentation for depth-aware clock. These are future capabilities, not requirements to block basic slideshow functionality. Depth layering should use a cached mask or efficient on-device pipeline if supported; clock remains readable and falls back to normal rendering when masks are unavailable. Do not assume Immich provides foreground segmentation masks suitable for this purpose.

### 7.5 Immich acceptance criteria

Approved albums load; invalid credentials and empty albums give actionable states; slideshow stays fluid; missing metadata is gracefully omitted; portrait and rotated images render correctly; caches are bounded and isolated; offline startup shows last permitted photo or fallback; revocation/album changes invalidate affected content; the photo panel describes the exact displayed asset, not a prefetched image.

## 8. Home, Ambient and Cinema modes

Use an explicit UI state machine rather than loosely coupled timers and visibility flags. Suggested states: Home, Ambient, Cinema/Media Browser, Overlay (with parent state), External App, and Edit Dock. A central navigation controller owns focus restoration and Back behavior.

| Mode | Visible content | Entry / exit |
|---|---|---|
| Home | Photograph, clock/date, profile selector, top controls, resume shelf, dock | Default launcher entry; return from apps |
| Ambient | Photograph, optional clock/date and location; other controls fade away | Configurable inactivity, suggested 60 seconds; first remote input restores Home without accidentally launching an app |
| Cinema / Media Browser | Plex artwork, media lists/details | Explicit navigation into media section; Back restores Immich home |
| Overlay | Settings, photo information, app library or profile menu over home | Explicit action; Back restores previous state/focus |

Idle timer counts actual user interaction, not background API traffic. Pause timer for settings/editing, respect platform screensaver and display sleep, and avoid overriding Android power policy. On return from external apps, refresh relevant data without unnecessarily resetting the photograph or focus. Cinema mode is optional and should not block P0. Ambient mode is a launcher presentation state, not a promise to replace the system screensaver; investigate a separate DreamService integration only if desired and supported.

## 9. Settings architecture

Suggested top-level settings categories:

| Category | Controls |
|---|---|
| Profiles & accounts | Add/edit authorized profiles, optional PIN, service linking, guest/startup behavior |
| Appearance | Clock, date format, locale, metadata visibility, motion, accent, contrast, safe area |
| Immich photography | Instance, authorized albums, test connection, slideshow interval, crop, local cache |
| Plex integration | Server selection, linked identity, resume feed, refresh, playback compatibility diagnostics |
| Applications & dock | Installed apps, edit favorites, sync scope, optional sideloaded apps |
| Ambient mode | Idle timeout, clock visibility, brightness behavior |
| Household & devices | Assigned household, device name, configuration revision, pairing/reconnect, local overrides |
| About & diagnostics | Build/version, integration health, sanitized logs, cache usage, refresh/reset actions |
| Android TV settings | Open supported system settings via Android intents, with fallback if unavailable |

Provide inline validation and explicit save/apply semantics for connection changes. No secrets in diagnostics. Distinguish profile, household and device scopes in the UI. A reset action must identify whether it clears cache, local preferences, service links, or entire device enrollment; do not combine them implicitly.

## 10. Optional centralized administration

### 10.1 Purpose and rollout

The user intends to deploy across households and devices. Start with a clear configuration model and local persistence even if the first release is fully local. A self-hosted management service is a proposed second phase, not a mandatory runtime dependency. Keep playback and image rendering independent of management availability. Do not assume the owner has chosen a backend language or deployment platform; inspect existing repository first.

### 10.2 Enrollment and operations

Proposed device enrollment: launcher displays a short-lived, single-use pairing code; authenticated administrator claims it, assigns household and device name, approves applicable profiles/album grants, then the TV receives a revocable device credential and versioned configuration. Use TLS, rate limits, expiration and sufficient code entropy; code alone must not grant admin access. Show explicit success/failure and allow restart. A household administrator may only manage their authorized household if delegated administration is implemented.

The web admin interface may manage households, devices, profile records, nonsecret integration references, theme/defaults, dock policy and allowed album sets; show last check-in and config version. Do not collect personal viewing histories or image originals centrally by default. Decide credential provisioning separately: prefer device-side authorization or a secure broker with least privilege; never distribute master service credentials as ordinary configuration JSON.

### 10.3 Configuration synchronization

Use schema-versioned configuration, revision/ETag or equivalent conflict handling, stable IDs, deterministic inheritance, and atomic validation/apply. Devices keep last known valid authorized config for offline startup subject to security expiry policy. Reject invalid revisions without corrupting working state. Define authority for edits: centrally locked policy vs editable preferences; resolve simultaneous changes predictably (revision checks, explicit conflict resolution or documented last-write-wins for nonsecurity settings). Revocation must deny future service access and purge affected local data when received. Never allow an offline device to imply revocation has already taken effect. Device removal and household reassignment require clearing old profiles, credentials and caches before enrollment in a different household.

## 11. Architecture and conceptual data model

### 11.1 Suggested module boundaries

Prefer existing architecture if equivalent. For a native Android implementation, Kotlin, Compose for TV, coroutines/Flow, DataStore for settings, Room or equivalent for structured cache, and Coil or equivalent for images are candidates, not mandatory replacements. Confirm the project's versions and Android TV support before adding dependencies.

```text
Home UI / Settings / App Library / Ambient UI
                   |
       State holders + focus/navigation controller
                   |
    Profile session / Effective configuration resolver
        |              |              |              |
    Plex provider   Immich provider   App catalog   Config sync
        |              |              |              |
    HTTPS client   HTTPS + cache   PackageManager  Local / optional remote
                   |
           Secure credentials + scoped persistence
```

Keep UI independent of HTTP endpoints, credentials and PackageManager details. Use typed results for loading, success, empty, stale, unauthorized, unavailable and unsupported. Inject clocks, dispatchers and provider clients for deterministic tests. Separate integration interfaces from provider-specific implementations. Avoid unnecessary service abstractions if existing code is simpler and still testable.

### 11.2 Illustrative entities (not a prescribed database schema)

| Entity | Essential fields |
|---|---|
| Household | id, name, authorizedProfileIds, defaults, allowedIntegrationRefs |
| Device | id, householdId, name, configRevision, localOverrides, lastActiveProfileId |
| Profile | id, householdId, displayName, avatarRef, profileType, preferences, linkedAccountRefs |
| IntegrationLink | id, profile/household scope, provider, endpoint/serverRef, externalIdentityId, credentialRef, capabilities, status |
| PhotoSource | instanceRef, albumIds, scope, slideshowPolicy, allowedMetadata |
| DockPreference | profileId, ordered app identities, optional device scope |
| InstalledApp | packageName, componentName, label, icon/banner ref, enabled, launchable |
| ResumeItem | provider, serverId, externalMediaId, mediaType, title, episode fields, durationMs, offsetMs, artRef, updatedAt, playbackCapability |
| PhotoAsset | instanceId, assetId, sourceAlbumId, metadata, previewRef, cache state |

Keep credentials in a separate secure store; never serialize actual tokens with these models. Use Android Keystore-backed credential encryption or an equivalent supported approach. Scope cache keys by household, profile and service identity/instance as applicable; do not key sensitive content only by media ID or URL. Handle database/schema migrations and logout/reset cleanup.

### 11.3 Provider capability model

Represent independently: supportsAuthentication, supportsResumeFeed, supportsArtwork, supportsNativeLaunch, supportsItemDeepLink, supportsVerifiedAccountHandoff, supportsPlaybackReporting, supportsPhotoRead, supportsPhotoWrite. Derive UI actions from verified capability, not merely provider name. Unknown is not supported until tested. Keep service versions/device compatibility in diagnostics. A mock provider may simulate capability for development but must never be presented as production data.

## 12. Security, privacy and resilience

- Threat model: a TV is shared hardware in a potentially different household; local users, network failures, stolen devices, compromised credentials, wrong-account playback and inappropriate photographs are material risks.
- Minimize credentials, permissions and personal data. No unrestricted Immich or Plex admin tokens in source control, APK assets, logs, analytics, crash reports, or shared config. Avoid cross-household reuse of secrets. Restrict backup/export of sensitive data; document key rotation and revocation.
- All API transport uses validated HTTPS wherever feasible; private LAN/CA setup must be explicit. Do not silently allow arbitrary cleartext URLs. Use bounded request timeouts, cancellation and retry with backoff/jitter. Redact token-bearing query parameters and headers from diagnostics.
- Cache isolation applies to image URLs, bitmaps, resume feeds and artwork, including in-memory caches and pending network responses. Clear old profile UI immediately on switching. Review whether caches on shared hardware need encryption or tighter retention. Guests must not be able to browse other household's private photos through the launcher.
- Never treat launcher-level profiles/PINs as strong system-level parental control. External apps, Android settings and alternate launchers may remain independently accessible. Explain limitations to owners.
- If integrations fail, preserve local app launching, clock, settings and fallback photo. Service errors must not block launcher startup or D-pad navigation. Avoid infinite loading. Provide retry/reconnect paths and show stale state when relevant.
- Respect Android lifecycle, memory pressure, network changes and activity recreation. Release or suspend unnecessary work while external apps are in foreground. Avoid broad background services, wake locks and battery/power overrides unless explicitly justified.
- No analytics or cloud dependency by default unless approved; optional diagnostics must be opt-in and sanitized.

## 13. Android TV platform compatibility

Research actual target devices, Android versions, Google TV vs Android TV vs OEM variants, distribution method, stock launcher behavior and available remotes. Launcher replacement/Home button behavior differs by OEM and OS; a manifest Home intent alone may not allow selecting a replacement on every device. Do not assume root, ADB, device-owner or system privileges. If a supported device requires manual setup, document it with a recovery path. Never silently disable the stock launcher. Validate reboot, Home, Back, app return, standby/wake, app install/update and recovery to system settings. Use supported Android APIs and avoid unofficial interception as a baseline.

Test real hardware, not emulator only: low-end TV stick, modern Google TV/Android TV device and at least one additional household device if available. Exact target models are not yet known. Verify focus, decoding and memory at actual TV resolution. Accessibility: readable contrast, focus indication, labels/content descriptions, reduced motion and non-long-press alternatives. Locale should include Danish/English if useful but no hardcoded date strings. Time uses device-local settings; no external time service necessary for the clock.

## 14. Research spikes and required evidence

Each spike should be a small reproducible experiment. Record device, OS, app/server version, permissions, sanitized requests/responses, outcomes and fallback. Prior discussion offered preliminary findings, not a fresh verification pass for this handoff.

| ID | Question | Evidence / exit criteria | Priority |
|---|---|---|---|
| R1 | Can separate Plex identities retrieve correct resume data? | Two real accounts, token lifecycle, distinct server feeds | P0 |
| R2 | Can official Plex client switch identity or accept an account-aware media deep link? | Verify actual account receiving playback progress; document fallback if unsupported | P0 |
| R3 | Which Immich version/endpoints support scoped album reads, previews and EXIF metadata? | Real authorized and denied cases; representative assets, portrait/orientation | P0 |
| R4 | How do installed apps resolve under package visibility rules? | Install/uninstall/disable tests and actual manifest requirements | P0 |
| R5 | Can target devices use this as default launcher reliably? | Home, reboot, wake, fallback recovery on real devices | P0 |
| R6 | How will households/devices be configured securely? | ADR covering local-first model, credentials, revocation and future pairing | P0 |
| R7 | Is YouTube account switching externally supported? | Official documented route or explicit unsupported conclusion; no scraping | P1 |
| R8 | Is Android Watch Next readable by this launcher, and is it identity-correct? | Permissions and real provider data on target OS; no assumptions | P1 |
| R9 | Can depth-aware clock work efficiently with personal photos? | On-device prototype, quality/performance and fallback | P1 |
| R10 | Can long press and focus navigation work across remotes? | D-pad tests including no-long-press fallback | P0 |

Useful starting references to verify against current versions: [Plex Support](https://support.plex.tv/), [community Python PlexAPI](https://python-plexapi.readthedocs.io/), [Immich API documentation](https://api.immich.app/), [Immich documentation](https://docs.immich.app/), [YouTube Data API revision history](https://developers.google.com/youtube/v3/revision_history), [Android TV developer documentation](https://developer.android.com/tv), [Android package visibility](https://developer.android.com/training/package-visibility), [Apple TV user guide](https://support.apple.com/guide/tv/welcome/tvos), [Google TV Help](https://support.google.com/googletv/). These are starting resources, not verified guarantees for specific endpoints or device behavior. Do not reuse preliminary claims without checking applicable versions.

## 15. Delivery roadmap

### Phase 0 — Repository discovery and spikes

Inventory existing implementation; identify reusable code; establish baseline build/tests; document architecture and current UX. Run R1–R6 and R10 as early as hardware/service access permits. Establish native playback fallback and household configuration approach before promising seamless account switching. Create ADRs for identity boundaries, configuration scope, credential storage, integration contracts and native playback.

### Phase 1 — P0 core launcher

1. Establish profile/household/device models and migration from current preferences.
2. Refine home layout and remote focus; relocate settings to top right; implement app library and editable dock.
3. Connect Immich read-only albums, slideshow, photo metadata, caching and fallback.
4. Connect Plex profile-scoped resume feed and safe native launch/handoff where verified.
5. Implement profile switching, credential linking, cache isolation and settings.
6. Validate offline startup, lifecycle, device differences and security acceptance tests.

P0 completion does not require inventing a Plex account-switching API; a tested and explicit manual fallback is acceptable unless owner makes seamless switching a release blocker. Report this decision before release.

### Phase 2 — P1 refinements

Ambient mode, richer photo info/actions subject to authorization, adaptive color, portrait layouts, optional Together profile, enhanced Plex navigation, device pairing and central management, sync, verified Watch Next/YouTube opportunities, and depth-clock prototype. Prioritize based on actual user feedback and R-spike results. Central admin may be moved earlier if deployment scale makes manual configuration impractical.

### Phase 3 — P2 optional extensions

Home Assistant overlay, optional movie lighting scenes, advanced photo schedules, memory features and any custom player exploration. Smart-home data and commands must be authorized by household; no automatic action merely from browsing a film card. Keep controls off home unless expressly requested.

## 16. Test plan and release gates

| Area | Essential cases |
|---|---|
| Profiles | A/B separation, optional shared/guest, rapid switches, restart, access denied, slow stale response |
| Plex | Correct resume identity, cross-device progress, revoked token, deleted item, empty feed, verified or explicit fallback handoff |
| Immich | Approved vs unapproved album, missing metadata, portrait/orientation, cache limits, offline, revocation, detail panel matches displayed photo |
| Dock | Launch, pin/unpin, reorder, cancel, app uninstall/reinstall, differing app sets, no accidental launch on long press |
| Remote | Every control reachable via D-pad, logical up/down, Back restores focus, overlay and ambient exit, no focus traps |
| Layout | 720p/1080p/4K, overscan, long titles, two or more profiles, bright/dark photos, locale/24-hour clock |
| Deployment | Restart, reboot, Home key, sleep/wake, app update, household reassign, recovery to stock launcher |
| Offline | Both integrations down, one down, management unavailable, expired cached authorization, storage pressure |
| Security | Secret redaction, no cross-household data, stale requests ignored, unauthorized album access, reset/revoke behavior |

Suggested initial performance targets to measure and refine on actual hardware: usable cached home within 2 seconds of warm start; responsive focus movement with no main-thread network/decoding; smooth slideshow and bounded memory during a multi-hour soak. These are proposed budgets, not measured performance. Automated tests should cover pure configuration resolution, profile race conditions, cache keys, resume formatting, app ordering, integration error mapping and state transitions. Integration tests use fake services plus opt-in real server tests with credentials outside source control. UI tests exercise D-pad and Back; manual hardware checks validate native apps, HDR/display behavior and OEM launcher constraints.

Release gate: build and tests pass, no critical profile leakage, dock usable offline, no secrets in logs, real hardware evidence recorded, fallback documented for unsupported native handoff, no unverified feature presented as working. Provide setup instructions and recovery steps.

## 17. Open product decisions for the owner

- Target TV devices, Android versions and distribution method (sideload/private distribution/store).
- Whether profiles should be exactly two by default or include optional Together and guest; whether any need PINs.
- Whether native Plex identity matching is a hard launch requirement or explicit manual selection is acceptable initially.
- Whether All Apps grid and Photo Information top-right button are preferred over original ellipsis and a single settings button.
- Whether favorite dock order should sync per person across all their devices or default to independent device layouts.
- Whether Immich albums are primarily household-shared, profile-specific, or a combination; guest/privacy policy and whether photo writes are wanted.
- Whether central administration must ship in first release and where it should run; ownership/delegation for other households.
- Default slideshow interval, idle timeout, clock/date style, photo metadata display, and ambient behavior.
- Whether Plex is the only home-screen Continue Watching provider for now or verified additional providers are desirable later.

Do not block initial repository analysis on these questions; use reversible defaults, note assumptions, and ask for decisions only when a change would be costly or security-sensitive.

## 18. Definition of done for the coding-agent handoff

The next coding session should return: (1) repository-specific gap analysis; (2) suggested implementation order and module/file map; (3) integration evidence and outstanding blockers; (4) any architectural decisions requiring owner input; (5) incremental implementation with tests as authorized. Do not attempt to implement every optional feature in one change. The north star is the photograph-first experience with trustworthy profile-specific Plex data and a clean, reliable TV app dock.
