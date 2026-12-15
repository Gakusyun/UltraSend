#!/usr/bin/env bash
# Dual-device interop smoke test for UltraSend.
# Requires the debug APK to be built and two devices/emulators connected via adb.
set -euo pipefail

cd "$(dirname "$0")/.."
APK="app/build/outputs/apk/debug/app-debug.apk"
PKG="com.chikika.ultrasend"
RECEIVER="$PKG/.DebugHarnessReceiver"
BASE="com.chikika.ultrasend.debug"

if [[ ! -f "$APK" ]]; then
  echo "Build the debug APK first: ./gradlew :app:assembleDebug" >&2
  exit 1
fi

mapfile -t SERIALS < <(adb devices | awk 'NR > 1 && $2 == "device" {print $1}')
if [[ ${#SERIALS[@]} -lt 2 ]]; then
  echo "Need at least two adb devices; found ${#SERIALS[@]}." >&2
  exit 1
fi
A="${SERIALS[0]}"
B="${SERIALS[1]}"
echo "Sender: $A  Receiver: $B"

for serial in "$A" "$B"; do
  adb -s "$serial" install -r "$APK" >/dev/null
  adb -s "$serial" shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
  adb -s "$serial" shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK 2>/dev/null || true
  adb -s "$serial" shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null
  adb -s "$serial" shell am broadcast -n "$RECEIVER" -a "$BASE.ENABLE" >/dev/null
done

echo "Waiting for multicast discovery..."
sleep 8
adb -s "$A" shell am broadcast -n "$RECEIVER" -a "$BASE.DUMP" >/dev/null
adb -s "$B" shell am broadcast -n "$RECEIVER" -a "$BASE.DUMP" >/dev/null

echo "Sending a generated file from $A to the first discovered peer..."
adb -s "$A" shell am broadcast -n "$RECEIVER" -a "$BASE.SEND" >/dev/null
sleep 10
adb -s "$A" shell am broadcast -n "$RECEIVER" -a "$BASE.DUMP" >/dev/null
adb -s "$B" shell am broadcast -n "$RECEIVER" -a "$BASE.DUMP" >/dev/null

echo
echo "Inspect with: adb logcat -s DebugHarness LocalSendServer TransferManager"
echo "Expected: a COMPLETED (or PARTIAL) transfer on both devices."
echo
echo "Compare checksums (sender source vs receiver download):"
echo "  adb -s $A shell sha256sum /sdcard/Android/data/$PKG/files/Download/UltraSend/smoke-*.txt"
echo "  adb -s $B shell sha256sum /sdcard/Download/UltraSend/*.txt"
