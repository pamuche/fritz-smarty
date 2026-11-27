# Smarty – FRITZ!Box Heizungssteuerung

Android app (Kotlin, Jetpack Compose) for controlling FRITZ!DECT radiator thermostats (e.g. Comet DECT, FRITZ!DECT 301/302) through a FRITZ!Box on your home network. The app UI is in German.

## Features

- **Overview**: one card per thermostat showing the set temperature (large) and the measured temperature (small), plus warnings next to the name (low battery, window open, not reachable, locked).
- **Drag to set temperature**: drag a card (or the dial on the detail page) up/down in 0.5 °C steps. Below 8 °C becomes *Aus*, above 28 °C becomes *Max*.
- **Jetzt alle aus** (power icon): switches every thermostat off once. The week plan takes over again at its next switch time.
- **Urlaub** (vacation switch at the bottom of the overview):
  - **On**: backs up the week plans and Komfort/Absenk temperatures of all thermostats (or their groups) on the phone, sets both temperatures to *Aus* and switches everything off. The date it was switched on is shown.
  - **Off**: writes the backup back and sets each thermostat to the temperature its plan wants right now.
- **Detail page per thermostat**:
  - Dial and quick buttons (Aus / Absenk / Komfort / Max) and the time of the next scheduled change.
  - The currently configured week plan, read-only.
  - A chart of the last 24 hours and device information.
  - **Bearbeiten**: opens the week plan editor. Paint Komfort/Absenk periods with your finger in 15-minute steps, copy days, and set the temperatures. Save to the thermostat, optionally also as a FRITZ!Box Vorlage.
  - **Vorlage wählen**: copies a Vorlage's plan and temperatures onto *this* thermostat only.
- **Vorlagen** (bookmark icon): lists the FRITZ!Box Smart Home templates with their plans. You can create, edit, delete, and apply them. *Anwenden* applies a Vorlage to all of its thermostats.
- **Groups**: if a thermostat belongs to a FRITZ!Box thermostat group, its week plan is read and saved on the group.

## Requirements

- An Android phone with Android 8.0 (API 26) or newer.
- The phone must be on the same network as the FRITZ!Box: home Wi-Fi, or a VPN such as the FRITZ!Box's own WireGuard.
- FRITZ!OS **7.30** (tested on a FRITZ!Box 7560). FRITZ!OS 8.x uses the same APIs but is untested, see [Limitations](#limitations).
- A FRITZ!Box user with these permissions (*System → FRITZ!Box-Benutzer*):
  - **Smart Home**: temperatures, device list, applying Vorlagen.
  - **FRITZ!Box Einstellungen**: week plans, vacation mode, creating/editing/deleting Vorlagen.

## Installation

1. Get the APK: either build it (see below) or use `app/build/outputs/apk/debug/app-debug.apk`.
2. Install it on the phone in one of two ways:
   - **Via USB**: enable *USB debugging* in the phone's developer options, connect the phone, then run:
     ```bash
     ~/Android/Sdk/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
     ```
   - **Manually**: copy the APK to the phone and open it. You have to allow installing apps from that source.
3. On first start, enter the host (default `fritz.box`), user name, and password, then tap **Speichern & verbinden**. The password is stored encrypted with the Android Keystore.

> **Linux and USB debugging:** if `adb devices` shows `no permissions`, add a udev rule for your phone's vendor ID. Sony, for example, is `0fce`:
> ```bash
> echo 'SUBSYSTEM=="usb", ATTR{idVendor}=="0fce", MODE="0660", GROUP="plugdev"' | sudo tee /etc/udev/rules.d/51-android.rules
> sudo udevadm control --reload-rules && sudo udevadm trigger
> ```

## Usage notes

- **Changes take up to 15 minutes to reach the thermostat.** Battery-powered DECT thermostats only wake up periodically to fetch changes from the FRITZ!Box. Pressing a button on the thermostat makes it sync immediately. The app shows the new value right away because the FRITZ!Box stores it immediately.
- **Komfort/Absenk = Aus**: a week plan only heats if the Komfort temperature is set (above *Aus*).
- **Editing a Vorlage re-creates it.** The FRITZ!Box can't modify a Vorlage, so saving creates a new one and deletes the old one, and its ID changes. Holiday or *Heizung aus* parts of a Vorlage are not kept when you edit it in the app (the editor warns about this).
- **Urlaub keeps the week plans on the box** and only sets the temperatures to *Aus*. The backup is deleted only after a complete restore. If restoring fails, switch Urlaub off again to retry.

## Building the APK

Requirements:

- **JDK 17**. A JRE is not enough, `javac` is needed.
- **Android SDK** with `platforms;android-35` and `build-tools;35.0.0`.

Setup (example for Linux without Android Studio):

```bash
# Android command-line tools
mkdir -p ~/Android/Sdk/cmdline-tools && cd ~/Android/Sdk/cmdline-tools
curl -LO https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
unzip commandlinetools-linux-*_latest.zip && mv cmdline-tools latest
yes | ./latest/bin/sdkmanager --sdk_root=$HOME/Android/Sdk --licenses
./latest/bin/sdkmanager --sdk_root=$HOME/Android/Sdk "platform-tools" "platforms;android-35" "build-tools;35.0.0"
```

In the project root, create `local.properties`. It is git-ignored and must never be committed:

```properties
sdk.dir=/home/<you>/Android/Sdk
# Optional, debug builds only: prefill the login screen
FRITZ_HOST=fritz.box
FRITZ_USER=
FRITZ_PASS=
```

If your default Java is not a JDK 17, point Gradle to one, e.g. in `~/.gradle/gradle.properties`:

```properties
org.gradle.java.home=/path/to/jdk17
```

Build:

```bash
./gradlew testDebugUnitTest   # unit tests (parsers, login hashing, week plan encoding)
./gradlew assembleDebug       # → app/build/outputs/apk/debug/app-debug.apk
```

`./gradlew assembleRelease` produces an unsigned release APK in `app/build/outputs/apk/release/`. Sign it with your own key (`apksigner`) before installing. Release builds never contain the `FRITZ_USER`/`FRITZ_PASS` prefill.

## How it talks to the FRITZ!Box

| Function | Interface |
|---|---|
| Login | `login_sid.lua?version=2` (PBKDF2, MD5 fallback) |
| Thermostats, groups, set temperature, 24 h stats, Vorlagen list/apply | official AHA HTTP interface `webservices/homeautoswitch.lua` |
| Week plans, Komfort/Absenk, vacation | web UI backend `data.lua`, page `home_auto_hkr_edit` |
| Vorlage details, create, delete | `data.lua`, pages `sh_organize` and `sh_templ_assi` |

The `data.lua` pages are not an official API and can change with FRITZ!OS updates. The app reads the plan back after every save and reports an error if the box didn't accept it.

## Limitations

- Only tested on FRITZ!OS 7.30. On FRITZ!OS 8.x, check that week plans, Vorlagen, and vacation mode work before you rely on them.
- Plain HTTP is used and is only allowed for `fritz.box` and `192.168.178.1`. If your box uses a different address, extend `app/src/main/res/xml/network_security_config.xml`.
- Temperature history is limited to the last 24 hours the FRITZ!Box provides.

## Project layout

```
app/src/main/java/de/smarty/fritz/
├─ data/fritz/     FritzClient (HTTP), FritzAuth, AHA/page/template parsers, WeekPlan
├─ data/local/     SettingsStore (encrypted credentials), PlanStore (vacation backup)
├─ data/           VacationManager
└─ ui/             overview, detail, plan editor, templates, settings, theme
app/src/test/      unit tests with recorded FRITZ!OS 7.30 responses
```
