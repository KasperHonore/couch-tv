# Another Chromecast with the Google home off (family fork)

Step by step, for setting up a second Chromecast with Google TV 4K the way the first one was set up: dumbtv's cleanup,
dumbtv home as a fallback, Couch TV as the only home, and the Google home switched off. **Family fork only**
(KasperHonore/couch-tv, the `family` branch): upstream couch-tv never switches the Google home off, and AGENTS.md
still says not to. Background: [FAMILY-FORK.md](FAMILY-FORK.md#google-home-off-2-4) and
[on-tv/README.md](../on-tv/README.md#google-home-off-family-fork-only). Issues #1 to #5.

**What was tested:** the first Chromecast, Android 14, build `UTTC.250917.004`, family build 0.13.19.1, then
0.13.19.2. Two cold reboots, an update from Couch TV's update button, and a power cut, each booting into Couch TV.

**Why this order:** cleanup first, then Couch TV, then the swap last. One change at a time, with the riskiest step
(switching the Google home off) after everything else works. If something breaks, you know which step did it.

In the commands below, `<ip>` is the Chromecast's address on your Wi-Fi and the ports are the ones the TV shows.

## 1. Connect

1. On the TV: Settings, System, About. Press OK on **Android TV OS build** until it says you are a developer.
2. Settings, System, Developer options, **Wireless debugging**: on. Tick **Always allow on this network**, then
   **Allow**. **Careful:** **Revoke USB debugging authorizations** sits directly above Wireless debugging in that
   list. Never press OK on it.
3. **Pair device with pairing code**, then on the computer: `adb pair <ip>:<pairing port> <code>`.
4. `adb connect <ip>:<port>`, with the port shown on the main Wireless debugging screen (not the pairing port).
   Port 5555 refuses connections on a Chromecast.
5. `adb shell getprop ro.build.id`. If it isn't `UTTC.250917.004`, go more carefully and check each step on the TV
   before the next.

Wireless debugging switches itself off at every reboot and comes back on a new port. Pairing survives reboots. Once
Couch TV's own link is connected (step 4.2), the app switches Wireless debugging back on after a restart by itself.

## 2. dumbtv cleanup (by hand)

dumbtv's own scripts refuse Google TV, so these go in by hand:

```sh
adb shell pm disable-user --user 0 com.google.android.feedback
adb shell pm disable-user --user 0 com.android.tv.feedbackconsent
adb shell pm disable-user --user 0 com.google.android.partnersetup
adb shell pm disable-user --user 0 com.google.android.apps.tv.dreamx
```

These are the entries from dumbtv's `data/androidtv/packages.txt` that were on the first Chromecast. On another build,
compare with `adb shell pm list packages` first, and never disable anything in dumbtv's
`data/androidtv/never-disable.txt`. Reboot once and check the TV still works normally.

## 3. dumbtv home as the fallback home

Download `dumbtv-home.apk` from the dumbtv releases (1.12 when tested), check its SHA-256 against dumbtv's
`launcher/version.env`, then:

```sh
adb install --user 0 dumbtv-home.apk
```

Don't use dumbtv's `launcher/install.sh`: it makes dumbtv home the default home. If Play Protect blocks the install:
`adb shell settings put global verifier_verify_adb_installs 0`, install, then
`adb shell settings delete global verifier_verify_adb_installs` straight after.

Since #1, Couch TV refuses to switch its own home off while it is the only home, so the fallback is a second safety
net, not a must. It's 54 KB, and an update showed no home chooser with it installed (#5).

## 4. Couch TV

1. Install the family **watch build**, `couch-tv-ontv-watch.apk`, from this fork's latest release:
   `adb install -r couch-tv-ontv-watch.apk`. The YouTube button fix (#3) and the Google home switch need it. Open
   Couch TV once.
2. **Couch TV's own link to the TV** (the switch in step 5 runs over it): on the TV, Developer options, Wireless
   debugging, **Pair device with pairing code**, and leave that screen open. On a phone, open
   `http://<ip>:5400/setup` and type the 6 digit code. The setup page then says "connected (wireless debugging)".
   Details: [on-tv/README.md](../on-tv/README.md#the-one-setup-step-let-the-tv-control-itself-adb).
3. On Couch TV's setup screen: **Make it my home** (the **Use as home screen** setting), then
   **Make Home open Couch TV**, which switches the Couch TV home watch on.
4. Check that Home opens Couch TV while the Google home is still on, and that Netflix and YouTube open.

## 5. Switch the Google home off

Couch TV's setup screen, Settings, **Undo Couch TV**, **Switch the Google home off**, then **Press again to switch it
off** (it is also in Home settings, About). It only shows when step 4 is done: the watch build, Couch TV's link
connected, and Couch TV holding the home. It sets Couch TV as the home by name, then switches off `setupwraith`, then
`launcherx` (#2). If any of that fails, it switches back on what it already switched off and says so.

Then:

1. Reboot twice. Switch Wireless debugging back on after each reboot if you want to check over ADB (or let Couch TV
   do it, and look up the new port on the Wireless debugging screen).
2. Each time it should start straight into Couch TV. Android's own `FallbackHome` for a few seconds first is normal.
3. Test the buttons: Home, Netflix and YouTube should work. The voice button won't: Google's assistant needs the Google
   home (`launcherx`), and switching only the setup app back on does not bring it back (#4). Use the phone remote's
   search or Ask instead.

## 6. Finish

```sh
adb shell pm disable-user --user 0 com.google.android.katniss
```

Voice can't work with the Google home off, so `katniss` (Google's assistant) only takes memory and turns on the mic dot
for nothing. Couch TV doesn't do this step itself.

## Checks

```sh
adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME   # dev.couchtv.ontv/.HomeAlias
adb shell pm list packages -d    # setupwraith, launcherx, katniss, feedback, feedbackconsent, partnersetup, dreamx
adb shell logcat -d -b crash     # empty
```

On the first Chromecast, free memory one minute after boot went from 525 MB (Google home on) to about 780 MB.

## Undo

Turn the assistant back on first, because Couch TV's undo doesn't touch `katniss`:

```sh
adb shell pm enable --user 0 com.google.android.katniss
```

Then, on the TV: Settings, Undo Couch TV, **Switch the Google home back on** (or Home settings, About). Or all of it over
ADB:

```sh
adb shell pm enable --user 0 com.google.android.apps.tv.launcherx
adb shell pm enable --user 0 com.google.android.tungsten.setupwraith
adb shell am force-stop com.google.android.katniss
```

The force stop matters: after the Google home comes back, the assistant keeps failing (`AccountIdMissing`) until it
starts again. Couch TV's own button does that for you.

To take Couch TV off as well, **Undo Couch TV** after the Google home is back on, then [UNINSTALL.md](UNINSTALL.md).
The dumbtv cleanup in step 2 is undone with `adb shell pm enable --user 0 <package>` for each of its four packages,
and dumbtv home with `adb uninstall` of its package (`adb shell pm list packages | grep -i dumbtv` shows the name).
