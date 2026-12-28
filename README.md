<img src="assets/icon.svg" width="96" height="96" alt="">

# ESPILCE

**Unofficial app for Canyon ECLIPS lights.** It controls the bike light and power system from Android. It talks to the bike over
Bluetooth LE, without an account or internet access. Not affiliated with Canyon Bicycles.

- **Power button** for both lights, and separate switches for front and rear
- **Widget** that switches the lights without opening the app
- **Reconnects** to the last bike when the app opens
- **Ride recording** of speed and battery power every 1, 2, 5, 10, 30 or 60 seconds, also with the
  screen off, with charts and CSV export
- Battery level, voltage, current and charging state
- **Battery history** of up to six months, with every measurement marked
- Material 3 Expressive with dynamic color, and a themed (monochrome) launcher icon

Requires Android 12 or newer.

## First connection

1. Wake the bike, open the app and tap **Search**.
2. Select the bike. Android asks for a PIN: the **last six digits of the ECLIPS serial number**, on the
   frame and on the Quick Start Guide. Android waits only 30 seconds, so have it ready.

The bike remembers up to three devices. If it stops accepting the phone, remove *Canyon Power Supply*
in the Android Bluetooth settings and pair again.

## Good to know

- The app is provided on a best-effort basis, without any warranty. The bike's firmware seems to provide its
  values for engineering rather than for riders, and their accuracy varies greatly. **Speed** is especially
  unreliable and can be far off.
- **Power** is the net power at the bike's battery (voltage × current): positive while it charges,
  negative while it drains. The bike reports neither the output of the dynamo nor that of the rider.
- A parked bike falls asleep after a few minutes. It then still reports the battery level, but not whether
  it charges, nor voltage and current. The app shows those as unknown until the wheel turns.
- There is no power-off command. The power button sends off (or on) to the front and then to the rear
  light, as the Canyon app does. If any light is on, it switches both off.
- The front lamp's own button is not reported by the bike, so the app can show "on" for a lamp that was
  switched off there.
- The app disconnects a few seconds after it is closed, unless a ride is being recorded.
- Without a connection the widget shows the battery level and when it was last read, not whether the
  lights are on. A tap on a button connects, reads the real state and toggles that.

## Build

Needs JDK 17 and the Android SDK (`local.properties` or `ANDROID_HOME`).

```
./gradlew testDebugUnitTest lintDebug
./gradlew assembleRelease    # app/build/outputs/apk/release/app-release.apk
```

Without a `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) the release is
signed with the local debug key.

`tools/fake_bike.py` simulates a bike on the emulator's virtual radio, including pairing.

## Protocol

From [canyon-eclips-ble](https://github.com/agners/canyon-eclips-ble); see also the
[Home Assistant integration](https://github.com/agners/ha-canyon-eclips). The app sends only the five
commands that the Canyon app uses: front on/off (`03`/`04`), rear on/off (`05`/`06`) and device info (`0E`).

## License

[MIT](LICENSE). The icons in the app are [Material Symbols](https://fonts.google.com/icons) (Apache 2.0).
