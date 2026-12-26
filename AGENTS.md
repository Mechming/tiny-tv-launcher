# Notes for whoever has to fix this

Written for the next agent or person. The launcher is one Java package without Gradle or libraries. `README.md` covers installing, building and the limits; this file covers what you can't see in the code. "Measured" means observed on the one TV this was built for: a 2018 Philips set (MediaTek MT5593), Android 8.0, 1.3 GB RAM.

## Find out what is wrong

```sh
adb connect <tv-ip>:5555                                  # gone while the TV is in deep sleep, back by itself after waking
adb logcat -d -s TinyTV AndroidRuntime                    # boot, wake-up, Netflix binding, crashes
adb shell dumpsys activity io.github.mechming.tinytv      # version, source, state of the Netflix binding
adb shell dumpsys activity processes | grep -E 'tinytv|netflix'
adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME
```

No usable home screen? This does not need one:

```sh
adb shell am start -n io.github.mechming.tinytv/.HomeActivity
adb shell pm enable com.google.android.tvlauncher         # the stock home, if it was disabled
adb shell cmd package set-home-activity com.google.android.tvlauncher/.MainActivity
```

## Where things are

| File | Job |
| --- | --- |
| `HomeActivity` | Input, menus, loader thread, receivers for the clock and package changes |
| `TileView` | Draws everything (cog, clock, tiles, outline) in one view; redraws only what changed |
| `AppStore`, `Order` | App list, saved order, hidden apps, banner cache. `Order` is pure Java and tested. |
| `Home` | Opens the home screen; state shared with the background parts |
| `BootReceiver` | Goes home after boot and after an update of this app |
| `ScreenReceiver` | Goes home after standby, detects deep sleep |
| `KeepWarm` | Keeps Netflix loaded and fresh |

## Things that broke before

- **Never start `HomeActivity` with an explicit component from code** (`Home.open`). Android then doesn't treat it as the home screen, and its process gets killed as a cached app. That also ends the Netflix binding and the wake-up handling.
- **No hardware acceleration.** A GL context alone cost about 36 MB.
- **Source banners cost 32 MB** until they were decoded subsampled and recycled (`AppStore.draw`, `trim`).
- **d8 from build-tools 34 crashes on classes compiled by javac 21** if they are anonymous, inner (non-static), or have generic bridge methods such as `Comparator<AppEntry>`. The code uses static nested classes and `Comparator<Object>`. No lambdas either: the platform 26 `android.jar` lacks `LambdaMetafactory`, which javac needs.
- **While this app is being updated, Android starts another home app.** Once that one hung, and even the HOME button was dead. `MY_PACKAGE_REPLACED` brings us back.
- **Play Protect blocked an APK with targetSdk 25** as unsafe; 26 and 34 were accepted.

## What the TV does (measured)

- **Cold boot:** the firmware opens live TV first. `LOCKED_BOOT_COMPLETED` reaches us 14 to 20 s later; `BOOT_COMPLETED` can take a minute and is not used, because it would pull people out of an app.
- **Wake:** live TV is resumed up to 2.4 s after the screen comes on. That is why `ScreenReceiver` goes home at 1.2 s and checks again at 2.7 s. Philips' own power broadcasts need a signature permission.
- **Standby has two steps:** light standby at once, deep sleep (suspend to RAM, no network) after 9 seconds to over a minute. `ScreenReceiver` tells them apart by comparing `elapsedRealtime` with `uptimeMillis`.
- **Netflix** finishes its activity when deep sleep begins. A process that has lost its activity logs `Destroying app process` and kills itself at the next start: 3.7 to 5.4 s instead of 0.4 to 0.5 s. `KeepWarm.refresh` replaces it on wake. In the first test after real deep sleep, Netflix ended itself during the unbind instead of being killed by us, the new process was ready 5.3 s after waking, and opening it at that moment took 1.9 s.
- **Known gap:** the launcher can't tell that the TV was woken with the remote's Netflix button.

## If Netflix stops being preloaded

`KeepWarm` depends on `com.netflix.ninja.NetflixService` being exported with the action of the same name. A Netflix update may change that; the log then says `keep warm: not available`. Check the manifest of the installed APK (`aapt2 dump xmltree --file AndroidManifest.xml base.apk`). The launcher works without it.

## Other changes on that TV

They are not part of this app, but explain its behaviour. All are reversible.

- `settings put global activity_manager_constants max_cached_processes=0`: only the last app stays in memory. Undo: `settings delete global activity_manager_constants`. Side effect: anything that is not home, bound or a running service dies within seconds.
- `cmd appops set <package> RUN_IN_BACKGROUND ignore` for YouTube, Prime Video and ZDF. Undo: `allow` instead of `ignore`.
- All three animation scales are 0.5.
- Disabled with `pm disable-user --user 0`; undo with `pm enable <package>`, list with `pm list packages -d`: the stock launcher and recommendations, Chromecast (`com.google.android.apps.mediashell`), Assistant and speech, unused Google apps, printing, two keyboards, SAT.1, Philips telemetry (`org.droidtv.candeebug`, `gel`, `usagelogger`), Philips recommendations, and the Philips browser (`org.droidtv.nettvbrowser`) with its web apps, and Philips' media player (`org.droidtv.contentexplorer`, the "Medien" tile: plays files from USB and the network). **Without that browser the red button (HbbTV) does nothing.**
- Left alone on purpose: Google Play services, Play Store (hidden in the launcher), tuner, EPG, `factorymonitor`.

## Releasing a fix

1. Raise `versionCode` and `versionName` in `AndroidManifest.xml`.
2. Run the test and `build.sh` as described in the README.
3. Sign with the owner's key (`KEYSTORE=...`). It is not in this repository. An APK signed with any other key only installs after uninstalling, which resets the tile order.
4. `adb install -r`, then check: tiles and cog, a reboot (home appears, Netflix gets bound), live TV for a minute (the launcher process must survive), and standby for more than two minutes.

Keep personal data out of this repository: no IP addresses, names, device or account ids.
