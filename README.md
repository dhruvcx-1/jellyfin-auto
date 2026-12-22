# Jellyfin Auto

Watch and listen to your self-hosted [Jellyfin](https://jellyfin.org/) server on your car's Android Auto screen. Jellyfin Auto renders the Jellyfin web client onto the car display, syncs your session with the Android Auto media browser, and turns your phone into a remote control.

Based on [YT Auto](https://github.com/begati/yt-auto) by Evandro Begati (GPL-3.0).

> [!WARNING]
> **Watching videos while driving is dangerous and, depending on your country, may be illegal.**
> Use it only while parked, or let a passenger handle it. **Use at your own risk: the authors take no
> responsibility** for fines, accidents, damage, or any other consequence of using this app.
> See also the [license](LICENSE) ("THERE IS NO WARRANTY FOR THE PROGRAM").

## Features

- **Self-hosted Jellyfin web UI in the car**: loads your server URL directly without forcing `/web`, so server-side redirects and custom web clients (e.g. `/remux`, `/web`, or reverse-proxy subpaths) work automatically with your account (username/password, Quick Connect, SSO, and reverse proxies).
- **HTTP LAN & HTTPS support**: supports both remote HTTPS servers and local `http://` servers (e.g. `http://192.168.1.50:8096`).
- **Automatic session sync**: sign in once on the phone and the WebView session (`localStorage` + cookies) is shared with the car display and REST API features.
- **Android Auto media browser**: **Continue Watching**, **Next Up**, **Latest**, **Favorites**, and **Libraries** with authenticated item artwork served via `ThumbProvider`.
- **Phone remote control**: browse on the phone and tap Play/Resume to cast straight to the car; play/pause, previous, next, seek bar, ±10 s, aspect ratio, and playback speed from the bottom remote bar.
- **Share & voice search**: share a Jellyfin item link to Jellyfin Auto to play it in the car, or use voice search (`MEDIA_PLAY_FROM_SEARCH`) to search your server and play the first match.
- **Touch gestures on the car screen**: double tap to skip ±10 s, tap the progress bar to jump, drag sideways to seek, drag up/down to scroll (with fling).
- **Steering wheel & now-playing controls**: play/pause, next, previous (tap to change item, hold to seek), and ±10 s actions.
- **Car-friendly extras**:
  - Video aspect ratio (**Fit** / **Fill** / **Stretch**), playback speed, and text size.
  - Background playback (keeps playing while Maps or another car app is on screen).
  - Optional audio-only cover while the car is moving (uses phone GPS speed; off by default).
  - Turn-by-turn overlay from Waze or Google Maps over the car screen (needs notification access).
  - Optional auto-return to home countdown when playback ends.
  - Optional resume on car reconnect.
- **Side-by-side install**: uses application ID `dev.jellyfinauto.app`, so it can coexist alongside YT Auto.

## Requirements

- Android 10 (API 29) or newer.
- Android Auto (phone projection or head unit).
- A reachable Jellyfin server (10.8 / 10.9 / 10.10+).

## Installation

Jellyfin Auto is not on the Play Store (Google does not allow video apps on Android Auto). Android Auto hides sideloaded navigation apps that were not installed by the Play Store, so a plain APK install may show only the media player in the car. **KingInstaller** installs the APK so Android Auto shows the full app.

### 1. Get the files

- **Jellyfin Auto**: build the `.apk` from source (see [Building from source](#building-from-source)).
- **KingInstaller**: download the latest `.apk` from <https://github.com/fcaronte/KingInstaller/releases>.

### 2. Install KingInstaller

Open the KingInstaller APK on your phone and install it (allow "install unknown apps" if prompted).

### 3. Install Jellyfin Auto with KingInstaller

<img src="docs/kinginstaller.jpg" alt="KingInstaller: select the APK, then Install as king" width="320" align="right">

1. Open KingInstaller and tap **Select APK to install** (1), then pick the Jellyfin Auto `.apk`.
2. Leave the install methods (Oppo/Realme/OnePlus, Root, Shizuku) **off**.
3. Tap **Install as king** (2) and confirm.

On some phones (for example Pixel or Xiaomi), see [Troubleshooting](docs/troubleshooting.md). On **Xiaomi, Redmi, and POCO**, go straight to the [Shizuku method](docs/troubleshooting.md#step-4-reinstall-with-kinginstallers-shizuku-method).

<br clear="right">

### 4. Connect to your server & use it

1. Open **Jellyfin Auto** on your phone.
2. Enter your Jellyfin server URL (e.g. `https://jellyfin.example.com` or `http://192.168.1.50:8096`) and tap **Connect**.
   - If `/System/Info/Public` is blocked (e.g. by a reverse proxy auth gate), tap **Load anyway**.
3. Sign in inside the Jellyfin web view. Your session is automatically synced for the car screen and Android Auto's media browser.
4. Connect to your car and open **Jellyfin Auto** from the Android Auto app list.

To switch servers later, tap the **Change server** icon in the phone app bar or open **Settings → Server → Change server**.

## On the car screen

Tap the page as on a phone. The car action strip gives quick access to **Back**, **Home**, **Play/Pause** (when media is active), and **Search** (using the native car keyboard). The side strip gives **Go to** (Home, Favorites, Search, and your Jellyfin libraries) and **Settings** while browsing, or **Previous**, **Next** (when available), and **Settings** during playback.

Gestures on active video:

- **Double tap** the right half to skip 10 s forward, left half to go 10 s back (tap again to keep adding ±10 s).
- **Tap the progress bar** (when the player OSD is visible) to jump to that point.
- **Drag sideways** across the video to seek (the screen width equals the full duration).
- **Drag up or down** to scroll pages with fling.

## Troubleshooting

App missing from the car, showing only the media player, Shizuku, installing from a computer, Unknown sources, or server connectivity issues: see **[Troubleshooting](docs/troubleshooting.md)**.

## Building from source

Requires JDK 17 and the Android SDK (API 35).

```bash
./gradlew testDebugUnitTest   # run unit tests
./gradlew assembleDebug       # app/build/outputs/apk/debug/jellyfin-auto-<version>-debug.apk
./gradlew assembleRelease     # app/build/outputs/apk/release/jellyfin-auto-<version>-release.apk
```

Note: `assembleRelease` is currently signed with the debug keystore for convenient local sideloading. Configure a dedicated release keystore in `app/build.gradle.kts` before distributing publicly.

To test without a car or phone, run `scripts/car-emulator.sh --install` to launch Jellyfin Auto on the Android Auto [Desktop Head Unit (DHU)](https://developer.android.com/training/cars/testing/dhu). See [docs/emulator.md](docs/emulator.md) for one-time setup.

## How it works

Android Auto only provides a raw drawing `Surface` to navigation-category apps. Jellyfin Auto registers a `NAVIGATION` `CarAppService` (`JellyfinCarAppService`), renders a `WebView` pointing at your Jellyfin server onto the surface via a `VirtualDisplay` + `Presentation`, and injects lightweight JS (`PageScripts.kt`) for playback state, gestures, aspect ratio, speed, and credential sync. A companion `MediaBrowserService` (`MediaService`) and `ThumbProvider` talk directly to your Jellyfin REST API using those synced credentials.

## Disclaimer

This is an unofficial project, not affiliated with or endorsed by Jellyfin or Google / Android Auto. "Jellyfin" is a trademark of its respective project; "Android Auto" is a trademark of Google LLC.

## License

[GPL-3.0](LICENSE). Derived from [begati/yt-auto](https://github.com/begati/yt-auto).
