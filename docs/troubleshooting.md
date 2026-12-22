# Jellyfin Auto: troubleshooting

Back to the [README](../README.md).

- [Jellyfin Auto doesn't show up in the car, or the car shows only the player](#jellyfin-auto-doesnt-show-up-in-the-car-or-the-car-shows-only-the-player)
  - [Why it happens](#why-it-happens)
  - [Start here](#start-here)
  - [Step 1. Check the car's app list](#step-1-check-the-cars-app-list)
  - [Step 2. Check the banner in the phone app](#step-2-check-the-banner-in-the-phone-app)
  - [Step 3. Reinstall with KingInstaller](#step-3-reinstall-with-kinginstaller)
  - [Step 4. Reinstall with KingInstaller's Shizuku method](#step-4-reinstall-with-kinginstallers-shizuku-method)
  - [Step 5. Turn on Unknown sources in Android Auto](#step-5-turn-on-unknown-sources-in-android-auto)
- [Server & playback issues](#server--playback-issues)
- [Advanced options: root or a computer](#advanced-options-root-or-a-computer)

## Jellyfin Auto doesn't show up in the car, or the car shows only the player

Symptoms:

- Jellyfin Auto is not in the car's app list.
- Or the car shows only a media player with tabs like Continue Watching and Libraries, no video. And the phone says
  **"Open Jellyfin Auto from the car's app list"**.

### Why it happens

Android Auto shows the full navigation-surface app only for apps it believes came from the Play Store. Jellyfin Auto is
installed from an `.apk` file, so it must be installed with **KingInstaller**, which records the Play Store as the
installer.

If you opened the `.apk` directly, from the browser or a file manager, or installed with `adb install`, the car may
hide the app or show only the media player. **This also applies to every update.**

### Start here

Everyone: do steps 1 and 2 first. Then, depending on your phone:

| Phone | Go to |
|---|---|
| Xiaomi, Redmi, POCO | [Step 4 (Shizuku)](#step-4-reinstall-with-kinginstallers-shizuku-method) |
| Oppo, realme, OnePlus | [Step 3](#step-3-reinstall-with-kinginstaller), with the Oppo/Realme/OnePlus method |
| Rooted phone | [Advanced options](#advanced-options-root-or-a-computer) |
| Other brands (Samsung, Motorola, Pixel...) | [Step 3](#step-3-reinstall-with-kinginstaller); if it doesn't work, step 4 and then step 5 |

Stop as soon as it works. After each step, restart the phone and reconnect to the car.

### Step 1. Check the car's app list

1. In the car, open Jellyfin Auto from the **app list** (the grid icon), not from the media card or media button.
2. Not in the list? On the phone, open Android Auto settings (Settings > Connected devices > Android Auto) and tap
   **Customize launcher**. Scroll the whole list, including **Hidden apps**, and make sure **Jellyfin Auto** is ticked.

### Step 2. Check the banner in the phone app

Open **Jellyfin Auto** on the phone. If a warning banner shows at the top:

- **"Reinstall with KingInstaller"**: you installed Jellyfin Auto another way. Go to step 3.
- **"Jellyfin Auto isn't registered as from the Play Store ... pick another method (Shizuku or Root)"**: the default
  KingInstaller method didn't work on this phone. Go to step 4.

No banner? The install is right. If the car still shows only the player, go to step 5.

### Step 3. Reinstall with KingInstaller

**Oppo, realme, and OnePlus:** turn on the **Oppo/Realme/OnePlus** method in item 4.

1. Build the Jellyfin Auto `.apk` (see the [README](../README.md#building-from-source)) and download KingInstaller from
   <https://github.com/fcaronte/KingInstaller/releases>.
2. Install KingInstaller normally.
3. Open KingInstaller, tap **Select APK to install**, and pick the Jellyfin Auto `.apk`.
4. Leave the methods (Oppo/Realme/OnePlus, Root, Shizuku) **off**, tap **Install as king**, and confirm.
5. Check the red line at the top of KingInstaller. It worked when it reads **"Installed by: com.android.vending"**.

### Step 4. Reinstall with KingInstaller's Shizuku method

[Shizuku](https://shizuku.rikka.app/) gives KingInstaller the permissions it lacks, without root or a computer.

#### 4.1 Install Shizuku

Download it from the [Play Store](https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api), open it, and
allow notifications.

<img src="help/shizuku-off.jpg" alt="Shizuku is not running, with Pairing and Start buttons" width="300">

#### 4.2 Turn on Developer options

Tap the build number 7 times in Settings > About phone (on Xiaomi/Redmi/POCO: **OS version** / MIUI version). In
Developer options, turn on **USB debugging**.

**Xiaomi, Redmi, and POCO only:**

- Also turn on **Install via USB** and **USB debugging (Security settings)** if present.
- In Settings > Apps > Shizuku > Battery saver, choose **No restrictions**.

#### 4.3 Pair and start Shizuku

<img src="help/shizuku-pairing.jpg" alt="Shizuku pairing steps" width="300" align="right">

1. Connect the phone to a Wi-Fi network.
2. In Shizuku, under **Start via Wireless debugging**, tap **Pairing**.
3. Open **Developer options** → tap the words **Wireless debugging** → turn it on → tap **Pair device with pairing code**.
4. Enter the six-digit code in Shizuku's notification.
5. Return to Shizuku and tap **Start** until it says **"Shizuku is running"**.

<br clear="right">

<img src="help/shizuku-on.jpg" alt="Shizuku is running" width="300">

#### 4.4 Install Jellyfin Auto through Shizuku

1. **Uninstall Jellyfin Auto** to clear the old installer record.
2. Open KingInstaller and turn on **Shizuku** under Installation Method. Allow access when prompted.
3. Tap **Select APK to install** and pick the Jellyfin Auto `.apk`.
4. Tap **Install as king** and confirm.
5. Verify KingInstaller reports **"Installed by: com.android.vending"**.

### Step 5. Turn on Unknown sources in Android Auto

<img src="help/aa-menu.jpg" alt="Android Auto settings, menu with Developer settings" width="300" align="right">

1. Open Android Auto settings on the phone.
2. Scroll down and tap **Version** about 10 times, then tap **OK**.
3. Tap **⋮** > **Developer settings**.
4. Turn on **Unknown sources**.
5. Restart the phone and reconnect to the car.

<br clear="right">

<img src="help/aa-unknown.jpg" alt="Android Auto developer settings with Unknown sources" width="300">

## Server & playback issues

- **Could not reach server:** check that your phone is on the same Wi-Fi/VPN as a local `http://` server, include the
  port (e.g. `http://192.168.1.50:8096`), or tap **Load anyway** if your server sits behind a reverse proxy auth page.
- **Media browser says "Not signed in":** sign in inside the Jellyfin WebView on the phone so `localStorage` credentials
  sync automatically to the app.
- **I can't sign in on the car:** sign-in works only on the phone; the car shares the same WebView session.
- **No turn instruction over the video:** allow notification access in the phone settings (**On-screen navigation**).
  Google Maps posts turn notifications only when the route starts on the phone; Waze works either way.
- **The phone says "Media plays in the car":** that's expected — the phone acts as the remote control while the car
  screen plays media.

## Advanced options: root or a computer

- **Rooted phone:** in KingInstaller, turn on **Root** and tap **Install as king**.
- **Computer:** avoid `adb install -i com.android.vending`. Android Auto 14+ rejects installs whose requester is
  `com.android.shell`.
