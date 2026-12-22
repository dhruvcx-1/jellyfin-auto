#!/usr/bin/env bash
# Boots the Android Auto emulator, starts the head unit server, and opens the DHU.
# One-time setup of the AVD: docs/emulator.md.
#
#   scripts/car-emulator.sh            # boot + server + DHU (DHU commands read from $FIFO)
#   scripts/car-emulator.sh --install  # same, then build and install the debug APK first
#   DHU_CONFIG=m4-stretch scripts/car-emulator.sh  # DHU with scripts/dhu/m4-stretch.ini (other screens)
#   DHU_CONFIG=rotary scripts/car-emulator.sh      # no touch, rotary controller (dpad commands, docs/emulator.md)
#
# Drive the DHU from another shell: echo "tap 44 440" > $FIFO ; echo "screenshot /tmp/car.png" > $FIFO
set -euo pipefail

SDK=${ANDROID_HOME:-$HOME/Android/Sdk}
AVD=${AVD:-jellyfin_auto_test}
SERIAL=${SERIAL:-emulator-5554}
FIFO=${FIFO:-/tmp/dhu.fifo}
AA=com.google.android.projection.gearhead
export ANDROID_SERIAL=$SERIAL

if [ -n "${DHU_CONFIG:-}" ] && [ ! -f "$(dirname "$0")/dhu/$DHU_CONFIG.ini" ]; then
  echo "No DHU config $DHU_CONFIG; pick one of: $(ls "$(dirname "$0")/dhu" | sed 's/\.ini$//' | tr '\n' ' ')" >&2
  exit 1
fi

if ! adb devices | grep -q "^$SERIAL\s*device"; then
  echo "Booting $AVD..."
  nohup "$SDK/emulator/emulator" -avd "$AVD" -no-snapshot-save -no-boot-anim >/tmp/emulator.log 2>&1 &
  adb wait-for-device
fi
until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 2; done
# Fake GPS fix (Maps on the car screen needs one); the emulator forgets it on every boot. Default: Av. Paulista, SP.
adb emu geo fix "${LON:--46.6564}" "${LAT:--23.5614}" >/dev/null

if [ "${1:-}" = --install ]; then
  ./gradlew -q assembleDebug
  adb install -r app/build/outputs/apk/debug/jellyfin-auto-*-debug.apk
fi

# Taps the center of the first UI node whose text or content-desc matches $1 (a regex).
tap() {
  local b
  b=$(adb exec-out uiautomator dump /dev/tty | grep -oE "(text|content-desc)=\"($1)\"[^>]*bounds=\"[^\"]+\"" | head -1 | grep -oE '[0-9]+' | tail -4 | tr '\n' ' ')
  [ -n "$b" ] || { echo "Not on screen: $1" >&2; return 1; }
  set -- $b
  adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}

# The head unit server does not survive a reboot; it is started from AA's developer menu (not exported to adb).
if ! adb shell dumpsys activity services $AA | grep -q DeveloperHeadUnitNetworkService; then
  echo "Starting the head unit server..."
  adb shell am start -n $AA/.companion.settings.DefaultSettingsActivity >/dev/null
  sleep 3
  tap 'More options|Mais opções'
  sleep 1
  tap 'Start head unit server|Iniciar servidor da unidade principal'
  sleep 2
fi

adb forward tcp:5277 tcp:5277 >/dev/null
rm -f "$FIFO"; mkfifo "$FIFO"
sleep infinity >"$FIFO" &   # keeps the fifo open so the DHU never reads EOF
echo "DHU running; send commands to $FIFO"
exec "$SDK/extras/google/auto/desktop-head-unit" ${DHU_CONFIG:+-c "$(dirname "$0")/dhu/$DHU_CONFIG.ini"} <"$FIFO"
