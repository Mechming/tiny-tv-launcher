# Tiny TV Launcher

[![Build](https://github.com/Mechming/tiny-tv-launcher/actions/workflows/build.yml/badge.svg)](https://github.com/Mechming/tiny-tv-launcher/actions/workflows/build.yml)

A home screen for old, slow Android TVs. It shows your TV apps in a grid and does little else.

On a TV with little RAM, the home screen competes for memory with the app you want to watch. This one is a single Java package without libraries, and the APK is a few dozen kB. It is drawn in software on purpose: on the TV below, hardware acceleration alone cost about 36 MB.

## Memory use

Measured on a 2018 Philips TV with Android 8.0 and 1.3 GB of RAM. PSS with the app in the foreground, from `dumpsys meminfo`. These are single measurements, so expect some variation.

| Home screen | PSS |
| --- | --- |
| Empty activity, for comparison | 7.6 MB |
| **Tiny TV Launcher** | **7.1 MB** just after installing, **9.6 MB** two minutes after a reboot |
| Early prototype of this grid, software rendered | 8.4 MB |
| The same prototype, hardware accelerated | 44.9 MB |
| FLauncher 0.18 | 37.5 MB |
| Google's stock Android TV home | 116 MB |

Opening menus loads Android's dialog code and adds a few MB.

## Features

- Grid of your TV apps, 6 per row, with cached banners, and a clock
- No animations, ads or telemetry, and no network permission
- A cog next to the clock opens the TV settings (press up from the first row)
- Long-press OK, or press MENU, to move or hide a tile, show hidden apps, open the TV settings or see the version
- Goes to the home screen after boot and after waking from standby. Some Philips TVs open live TV instead.
- Keeps Netflix loaded in the background by staying bound to a service that Netflix exports. This uses memory for Netflix that the table does not include. After deep sleep it replaces a used Netflix process with a fresh one: a used one restarts itself when you open it, which took 4 to 5 seconds on the test TV instead of about half a second. That part does nothing on Android 14 and later.
- English and German

## Install

You need `adb` on a computer in the same network, and network (or USB) debugging enabled in the TV's developer options. Get the APK by [building it](#build), then run the script with your TV's IP address:

```sh
./install.sh 192.0.2.10
```

Or do the same by hand:

```sh
adb connect 192.0.2.10
adb install -r tiny-tv-launcher.apk
adb shell cmd package set-home-activity io.github.mechming.tinytv/.HomeActivity
```

The app is built for Android 5.0 and later. The last command needs Android 7 or later. On older versions, press HOME and choose the launcher there.

## Go back to the old launcher

Uninstall this one, and the TV falls back to its other home screen:

```sh
adb uninstall io.github.mechming.tinytv
```

To keep both installed, set the old one as home. `install.sh` prints the exact command for your TV. For Google's stock home it is:

```sh
adb shell cmd package set-home-activity com.google.android.tvlauncher/.MainActivity
```

If you disabled the old launcher, enable it before you uninstall this one, or the TV has no home screen: `adb shell pm enable <package>`.

## Settings

There is no settings screen for these yet. The app reads them from its SharedPreferences file `settings`:

| Key | Meaning |
| --- | --- |
| `keep_warm` | Which app is kept loaded (Netflix) |
| `home_on_wake` | Whether to go to the home screen after standby |

A normal install does not let `adb` edit that file. For now, the practical way to change them is to change the defaults in the source and rebuild.

## Known limits

- After a cold boot, live TV can be visible for 15 to 20 seconds on Philips sets, until the firmware lets apps run.
- After standby, live TV can flash up for about a second before the home screen appears.
- If you wake the TV with the remote's Netflix button, the launcher can't tell. Netflix stayed in front in the one test so far, but if it opens within about 3 seconds, the launcher may cover it.
- Tested on one TV model only.

## Something is broken

[AGENTS.md](AGENTS.md) explains how to diagnose the launcher on the TV, what broke before and how the TV behaves. The launcher shows this repository's address under *About* in its menu, and prints it in `adb logcat -s TinyTV`.

## Build

There is no Gradle project. You need a JDK (11 or later), `zip`, the Android build-tools and one Android platform. CI uses JDK 17, build-tools 34.0.0 and platform 26.

```sh
export JAVA_HOME=/path/to/jdk
export BUILD_TOOLS="$ANDROID_HOME/build-tools/34.0.0"
export PLATFORM="$ANDROID_HOME/platforms/android-26"
./build.sh
```

| Variable | Meaning |
| --- | --- |
| `JAVA_HOME` | JDK directory, required |
| `BUILD_TOOLS` | Build-tools directory, required |
| `PLATFORM` | Directory that contains `android.jar`, required |
| `KEYSTORE` | Signing key, default `debug.jks`. Created if missing. The password must be `android`. |
| `OUT` | Path of the APK, default `tiny-tv-launcher.apk` |

Keep your keystore. Android only installs an update over an existing app if both are signed with the same key. Every CI build is signed with a new throwaway key, so a CI build cannot update an installed copy: uninstall the old one first, which also resets your tile order.

The code that orders the tiles is plain Java, and its test runs without Android:

```sh
javac -d /tmp/tinytv-test -sourcepath src test/OrderTest.java
java -cp /tmp/tinytv-test io.github.mechming.tinytv.OrderTest
```

## License

[MIT](LICENSE). This project is not affiliated with Netflix, Philips or Google.
