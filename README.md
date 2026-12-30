# Quick Panel

A replacement pull-down control panel for Android 8 and newer, styled after Android 17.
The layout, gestures and animation are written in Rust; the Android side is Java.

**Download:** get the APK from the [latest release](../../releases/latest).

## Features
- Brightness and media volume sliders, with call, ring, notification and alarm volume behind the arrow
- Wi-Fi, Bluetooth, Do Not Disturb, torch, rotation and more toggles, with Wi-Fi and Bluetooth lists
- Music controls and notifications
- Popups for new notifications, attached to the top edge or floating: pull down to open one out,
  swipe it sideways to dismiss it, flick it up to hide it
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

Version 1.1 was tested on an Android 11 emulator. Phone makers change the system panel, so
toggles that go through it may behave differently on your phone.

## Hide your phone's own popups (optional)
The Attached popup style covers Android's banner without any extra step. To remove the banner
altogether, the app needs one permission, given once. It stays after a restart.

**With Shizuku** (no computer, Android 11 and newer)
1. Install [Shizuku](https://shizuku.rikka.app/).
2. Tap *Build number* seven times in *About phone* to turn on Developer options.
3. Connect to Wi-Fi and turn on *USB debugging* and *Wireless debugging* there.
4. In Shizuku tap *Pairing*, then in *Wireless debugging* tap *Pair device with pairing code*
   and type the code into Shizuku's notification.
5. Tap *Start* in Shizuku.
6. In Quick Panel tap *Hide your phone's own popups*, then *Allow Shizuku*.
7. Turn on the *Hide Android's own popups* switch.

**With a computer**: turn on USB debugging, run
`adb shell pm grant com.ibop.quickpanel android.permission.WRITE_SECURE_SETTINGS`, then turn on the switch.

On Oppo, Realme and OnePlus you may also need *Disable permission monitoring* in Developer options.
Turning *Notification popups* off brings Android's banners back. Do that before uninstalling.

## Build
`.github/workflows/apk.yml` builds it on GitHub Actions. Locally: build `core` with
[cargo-ndk](https://github.com/bbqsrc/cargo-ndk) into `app/src/main/jniLibs`, then `gradle :app:assembleRelease`.
