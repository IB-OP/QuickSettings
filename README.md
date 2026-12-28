# Quick Panel

A replacement pull-down control panel for Android 8 and newer, styled after Android 17.
The layout, gestures and animation are written in Rust; the Android side is Java.

**Download:** get the APK from the [latest release](../../releases/latest).

## Features
- Brightness and media volume sliders, with call, ring, notification and alarm volume behind the arrow
- Wi-Fi, Bluetooth, Do Not Disturb, torch, rotation and more toggles, with Wi-Fi and Bluetooth lists
- Music controls and notifications
- A two-column landscape layout with full-size buttons
- Light and dark themes, wallpaper or custom accent colour

## Install
1. Install the APK. Android may ask you to allow installing from your browser.
2. Open Quick Panel and follow the set-up steps. If the accessibility switch is greyed out,
   open the app's info page, tap the three dots and choose "Allow restricted settings".
3. Swipe down from the top of the screen.

## Good to know
Android does not let apps flip airplane mode, mobile data, hotspot, location and a few others.
For those the panel opens your phone's quick settings behind itself and taps the tile, so the
tile must exist there.

Version 1.0 was tested on an Android 11 emulator. Phone makers change the system panel, so
toggles that go through it may behave differently on your phone.

## Build
`.github/workflows/apk.yml` builds it on GitHub Actions. Locally: build `core` with
[cargo-ndk](https://github.com/bbqsrc/cargo-ndk) into `app/src/main/jniLibs`, then `gradle :app:assembleRelease`.
