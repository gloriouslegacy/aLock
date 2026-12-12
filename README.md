# aLock

English | [한국어](README.ko.md)

A tiny Android app for the **Unihertz Titan 2 Elite** that turns the screen off from a home screen icon, without breaking fingerprint or face unlock.

> [!IMPORTANT]
> aLock is made for the Titan 2 Elite only. **It does not work on Samsung Galaxy phones**, and no other phone is supported. See [Supported devices](#supported-devices).

Many "screen off" apps lock the phone through the device admin or accessibility lock command, and some phones then ask for your PIN instead of your fingerprint or face. aLock never uses those commands. It triggers the screen-off feature your phone already has, so the phone locks the way the manufacturer intended.

## How it works

Tap the padlock icon, and aLock does one of two things:

1. **Lock tile.** aLock covers the screen in black, opens Quick Settings behind the cover, and presses the built-in lock tile. You only see the screen go dark.
2. **Double tap (fallback).** If the tile is missing or does nothing, aLock goes to the home screen, finds an empty spot, and double-taps it. The phone's own double-tap feature turns the screen off. Icons and widgets are avoided, and nothing is tapped if there is no empty spot.

On the Titan 2 Elite running Android 17, measured from app start to screen off:

| Method | Median time | Screen turned off |
|---|---|---|
| Lock tile | 0.41 s | 13 of 13 |
| Double tap, with the tile removed | 2.36 s | 4 of 4 |

## Supported devices

| Device | Status |
|---|---|
| Unihertz Titan 2 Elite | Supported |
| Samsung Galaxy | **Does not work.** Samsung's home screen ignores taps made by apps, so aLock cannot turn the screen off. It only shows a message asking you to double-tap an empty spot yourself. Tested on a Galaxy S10e with One UI 4.1 |
| Any other phone | Not supported and not tested |

The app installs on Android 11 or later, but that does not mean it works on your phone. The app's interface is in Korean only.

## Install

1. Download the APK from [Releases](https://github.com/gloriouslegacy/aLock/releases).
2. Install it over USB. Google Play Protect may block the app when it is opened from a file manager, browser, or messenger, because it asks for accessibility access.
   ```
   adb install -r --no-incremental alock-0.1.2.apk
   ```
3. Turn on the double-tap screen-off feature under **Settings > Display**.
4. Tap the padlock icon and follow the prompt to turn on accessibility access for aLock. If Android says the setting is restricted, open **Settings > Apps > aLock > ⋮ > Allow restricted settings** and try again.

Keep the lock tile in Quick Settings, or aLock will use the slower double tap. To open the settings screen later, long-press the icon and choose **설정** (Settings).

## Privacy

- **No internet permission.** The app cannot send anything anywhere by itself.
- **Accessibility access is used only to** find an empty spot, go to the home screen, double-tap, press the lock tile, and cover the screen while doing so.
- **Screen text is not collected.** aLock reads item positions and types. The only text it reads is Quick Settings tile descriptions, which it compares with the lock tile's name and does not store.
- **Logs stay on the phone.** They contain results, timings, tap coordinates, and basic status such as the manufacturer and current launcher. They leave the phone only if you export and share them yourself.

## Known limitations

- A system update can change the Quick Settings layout. aLock then falls back to the slower double tap.
- While the screen is covered in black (3 seconds at most), touches still reach whatever is underneath.

## Build

You need JDK 17 or later and the Android SDK (API 36).

```
./gradlew :app:assembleDebug        # build
./gradlew :app:testDebugUnitTest    # unit tests
./gradlew :app:lintDebug            # lint
```

The app is written in Kotlin with plain Android Views. Design documents are in [`docs/`](docs/) (Korean).

## License

[MIT](LICENSE)

## Disclaimer

aLock is an independent project and is not affiliated with Unihertz, Samsung, or Google.
