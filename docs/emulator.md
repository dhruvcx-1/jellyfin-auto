# Car emulator: Android Auto without a phone

Jellyfin Auto is run, debugged and tested on an Android emulator that projects Android Auto to the
[Desktop Head Unit (DHU)](https://developer.android.com/training/cars/testing/dhu). No phone or car is needed.

Once it is set up, one command runs it:

```bash
scripts/car-emulator.sh            # boots the AVD, starts the head unit server, opens the DHU
scripts/car-emulator.sh --install  # same, but builds and installs the debug APK first
```

While it runs, the DHU reads commands from `/tmp/dhu.fifo`:

```bash
echo "tap 44 440" > /tmp/dhu.fifo                 # app grid / dashboard toggle (screen is 800x480)
echo "screenshot /tmp/car.png" > /tmp/dhu.fifo
```

A screenshot lands a moment after the command; wait for the file instead of sleeping:

```bash
rm -f /tmp/car.png; echo "screenshot /tmp/car.png" > /tmp/dhu.fifo
until [ -s /tmp/car.png ]; do sleep 0.2; done   # never returns while the DHU is not connected
```

### Cars without a touchscreen (rotary controller)

`DHU_CONFIG=rotary scripts/car-emulator.sh` opens the DHU with touch off and a rotary controller, like a BMW iDrive.
Drive it with `dpad` commands:

```bash
echo "dpad up" > /tmp/dhu.fifo            # from the Android Auto bar into the app's buttons
echo "dpad rotate right" > /tmp/dhu.fifo  # next button (rotate left: previous)
echo "dpad click" > /tmp/dhu.fifo         # press the focused button ("dpad center" is not a command)
echo "dpad back" > /tmp/dhu.fifo
```

`dpad left|right|up|down` move the focus, and in a map's pan mode they arrive as `onScroll` of 75 px. `tap` does
nothing in this mode. The DHU's `help` lists every command.

## Why an emulator works when a tablet does not

Android Auto (`com.google.android.projection.gearhead`) needs the privileged permission
`REQUEST_COMPANION_PROFILE_AUTOMOTIVE_PROJECTION`. Without it, the `:car` process crashes on connect with
`Failed to register vehicle with CDM`.

Only an Android Auto that ships in `/system` or `/product/priv-app` gets that permission. Phones have it there. The
"Google Play" emulator images ship a stub at `/product/priv-app/AndroidAutoStubPrebuilt`, and installing the real
Android Auto over that stub makes it an updated privileged system app.

A sideloaded Android Auto on a device that has no stub, such as a Galaxy Tab, never gets the permission, and the DHU
stays black.

## One-time setup on a new machine

### 1. SDK packages

You need JDK 17, the Android SDK, and KVM (`/dev/kvm` must be readable and writable by your user). Then install these
packages:

```bash
sdkmanager "platform-tools" "emulator" "build-tools;35.0.0" \
  "system-images;android-34;google_apis_playstore;x86_64" \
  "extras;google;auto"          # the DHU, at $ANDROID_HOME/extras/google/auto/desktop-head-unit
```

The image must be `google_apis_playstore`. Neither `google_apis` nor AOSP ships the Android Auto stub.

### 2. Create the AVD

```bash
avdmanager create avd -n jellyfin_auto_test -d pixel_7 \
  -k "system-images;android-34;google_apis_playstore;x86_64"
emulator -avd jellyfin_auto_test -no-boot-anim &
adb -s emulator-5554 shell pm path com.google.android.projection.gearhead   # must print .../AndroidAutoStubPrebuilt.apk
```

To use another AVD name, pass it as `AVD=name scripts/car-emulator.sh`.

### 3. Install the real Android Auto over the stub

The Play Store on the emulator may not offer Android Auto, so get the bundle from
[APKMirror](https://www.apkmirror.com/apk/google-inc/android-auto/).

Pick the latest **stable** release (`x.y.66xx`; skip the `x.y.16xx` "daily" builds) and its **arm64-v8a** bundle
(`.apkm`). There is no x86_64 build, and the x86_64 emulator runs arm64 code by translation.

```bash
mkdir aa && unzip android-auto.apkm -d aa && cd aa
# Check that Google signed it. The signer digest must be one of Android Auto's known certs:
#   1ca8dcc0bed3cbd872d2cb791200c0292ca9975768a82d676b8b424fb65b5295 (current)
#   fdb00c43dbde8b51cb312aa81d3b5fa17713adb94b28f598d77f8eb89daceedf (original)
$ANDROID_HOME/build-tools/35.0.0/apksigner verify --print-certs base.apk | grep 'Signer #1 certificate SHA-256'
adb -s emulator-5554 install-multiple base.apk split_config.arm64_v8a.apk split_config.xxhdpi.apk \
  split_config.en.apk split_config.pt.apk
adb -s emulator-5554 shell dumpsys package com.google.android.projection.gearhead \
  | grep 'REQUEST_COMPANION_PROFILE_AUTOMOTIVE_PROJECTION: granted=true'   # proves it is privileged
```

### 4. Permissions

Grant the runtime permissions:

```bash
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION READ_PHONE_STATE CALL_PHONE READ_CONTACTS RECORD_AUDIO \
         BLUETOOTH_CONNECT BLUETOOTH_SCAN POST_NOTIFICATIONS READ_CALL_LOG SEND_SMS RECEIVE_SMS READ_CALENDAR; do
  adb -s emulator-5554 shell pm grant com.google.android.projection.gearhead android.permission.$p
done
```

Notification access has to be turned on by hand; `cmd notification allow_listener` is not enough. On the emulator, go
to **Settings › Notifications › Device & app notifications › Android Auto** and turn on **Allow notification access**.

### 5. Language and location

Set the system language to Brazilian Portuguese. The emulator's `-change-locale` flag does not work on Play images,
so do it on the emulator:

1. Open **Settings › System › Languages**.
2. Tap **Add a language › Português › Brasil**.
3. Drag **Português (Brasil)** to the top and tap **Change**.

The setting persists (`adb shell getprop persist.sys.locale` prints `pt-BR`).

For location, turn it on and let Maps use it:

```bash
adb -s emulator-5554 shell settings put secure location_mode 3
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION; do
  adb -s emulator-5554 shell pm grant com.google.android.apps.maps android.permission.$p
done
```

The emulator forgets the GPS fix on every boot, so `scripts/car-emulator.sh` sets it again each run. The default is
Av. Paulista, São Paulo; to use another place, run `LAT=-22.95 LON=-43.21 scripts/car-emulator.sh`.

### Screenshots for the READMEs

Each README shows the car and phone in its own language (`docs/<name>.png` for English, `docs/<name>.pt-BR.png`,
`docs/<name>.es.png`); `docs/car-turn.png` has no text and is shared. Take them with
`DHU_CONFIG=m7-720p scripts/car-emulator.sh` (1280x720), the system language set as above, and YouTube's language set
by opening `https://m.youtube.com/?hl=en&gl=US&persist_hl=1&persist_gl=1` in the car page (CDP).

The status bars show 5G instead of H with:

```bash
adb shell cmd phone set-allowed-network-types-for-users -s 0 10000000000000000000   # NR only: the car shows 5G
d() { adb shell am broadcast -a com.android.systemui.demo -e command "$@"; }         # clean phone status bar
adb shell settings put global sysui_demo_allowed 1
d enter; d clock -e hhmm 1200; d battery -e level 100 -e plugged false
d network -e mobile show -e datatype 5g -e level 4 -e wifi hide; d notifications -e visible false
```

`d exit` leaves the demo mode.

### 6. Android Auto developer mode

On the emulator, open Android Auto's settings:

```bash
adb -s emulator-5554 shell am start -n com.google.android.projection.gearhead/.companion.settings.DefaultSettingsActivity
```

Scroll to the bottom, tap **Version** 10 times, and confirm the dialog. The **⋮** menu now has **Start head unit
server**. `scripts/car-emulator.sh` taps it for you on every boot.

### 7. First connection

1. Run `scripts/car-emulator.sh --install`.
2. On the emulator, accept **Welcome to Android Auto › Continue**.
3. If the DHU still asks for notification access, close the DHU and run the script again. Android Auto only re-reads
   the permissions on a new connection.

Jellyfin Auto is in the car's app grid.

## Gotchas

- **Several devices:** with a phone or tablet plugged in as well, every `adb` command needs `-s emulator-5554`. The
  script sets `ANDROID_SERIAL` for its own calls.
- **Server stops:** the head unit server stops on every emulator reboot and on `am force-stop` of Android Auto.
  The script starts it again, because adb cannot (the service is not exported).
- **Reinstalling:** after reinstalling the Jellyfin Auto APK while the DHU is connected, Android Auto can keep stale
  resources (wrong icons). Reconnect the DHU by running the script again.
- **DHU never connects:** the DHU's log is buffered when it goes to a file, so a missing "connected" line proves
  nothing; a `screenshot` that never lands does. If a restarted DHU stays black, stop and start the head unit server
  from Android Auto's **⋮** menu (step 6), then run the script again.
- **Real car:** a plain `adb install` is fine for the DHU, but a real car hides the app. Install through KingInstaller
  for car tests (see the README).
