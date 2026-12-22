# Jellyfin Auto

Run, implement, test, and debug on the car emulator rather than only on a phone:

```bash
scripts/car-emulator.sh --install   # build + install debug, boot AVD, start head unit server, open the DHU
echo "tap 44 440" > /tmp/dhu.fifo    # drive the DHU (800x480): tap X Y, screenshot /path.png
```

Setup on a new machine: [docs/emulator.md](docs/emulator.md).
Use a real phone for real-car checks (installs must go through KingInstaller; see README).

## Useful commands

```bash
./gradlew testDebugUnitTest          # JVM unit tests
./gradlew assembleDebug              # app/build/outputs/apk/debug/jellyfin-auto-1.0-debug.apk
./gradlew assembleRelease            # app/build/outputs/apk/release/jellyfin-auto-1.0-release.apk
```
