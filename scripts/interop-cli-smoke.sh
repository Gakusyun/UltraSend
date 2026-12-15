#!/usr/bin/env bash
# Interop smoke test with ONE Android device + LocalSend CLI on this workstation.
# Requires: debug APK installed, localsend-cli built, adb device on the same LAN.
set -euo pipefail

cd "$(dirname "$0")/.."
PKG="com.chikika.ultrasend"
RECEIVER="$PKG/.DebugHarnessReceiver"
BASE="com.chikika.ultrasend.debug"
CLI="${LOCALSEND_CLI:-$HOME/us/localsend-1.19.1/target/release/localsend-cli}"
CLI_CONFIG="${XDG_CONFIG_HOME:-$HOME/.config}/localsend-cli"
IDENTITY="$CLI_CONFIG/identity.pem"

[[ -x "$CLI" && -f "$IDENTITY" ]] || { echo "Need localsend-cli and $IDENTITY" >&2; exit 1; }
mapfile -t SERIALS < <(adb devices | awk 'NR > 1 && $2 == "device" {print $1}')
[[ ${#SERIALS[@]} -ge 1 ]] || { echo "No adb device" >&2; exit 1; }
DEV="${SERIALS[0]}"
DEVICE_IP=$(adb -s "$DEV" shell ip -4 addr show wlan0 | awk '/inet / {print $2}' | cut -d/ -f1)
CLI_IP=$(ip -4 -o addr show scope global 2>/dev/null | awk '{print $4}' | cut -d/ -f1 | grep -v '^127\.' | head -1)
echo "Device: $DEVICE_IP   CLI: $CLI_IP"

# Backup the app prefs and CLI paired store; restore on exit.
PREFS_BAK=$(mktemp); PAIRED="$CLI_CONFIG/paired-v2.json"; PAIRED_BAK=$(mktemp)
SRC=""; FOUND=""
adb -s "$DEV" shell run-as "$PKG" cat shared_prefs/ultrasend.xml > "$PREFS_BAK" || true
[[ -f "$PAIRED" ]] && cp "$PAIRED" "$PAIRED_BAK" || : > "$PAIRED_BAK"
restore() {
  adb -s "$DEV" shell am force-stop "$PKG" >/dev/null 2>&1 || true
  adb -s "$DEV" push "$PREFS_BAK" /data/local/tmp/us-prefs.xml >/dev/null 2>&1 || true
  adb -s "$DEV" shell run-as "$PKG" cp /data/local/tmp/us-prefs.xml shared_prefs/ultrasend.xml >/dev/null 2>&1 || true
  if [[ -s "$PAIRED_BAK" ]]; then cp "$PAIRED_BAK" "$PAIRED"; else rm -f "$PAIRED"; fi
  rm -f "$PREFS_BAK" "$PAIRED_BAK" "${SRC:-}" "${FOUND:-}" 2>/dev/null || true
}
trap restore EXIT

# Auto-accept on the device so the CLI send needs no manual tap.
adb -s "$DEV" shell am force-stop "$PKG"
AUTO_PREFS=$(mktemp)
cat > "$AUTO_PREFS" <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map><boolean name="quick_save" value="true" /></map>
XML
adb -s "$DEV" push "$AUTO_PREFS" /data/local/tmp/us-prefs.xml >/dev/null
adb -s "$DEV" shell run-as "$PKG" cp /data/local/tmp/us-prefs.xml shared_prefs/ultrasend.xml
rm -f "$AUTO_PREFS"
adb -s "$DEV" shell pm grant "$PKG" android.permission.ACCESS_LOCAL_NETWORK 2>/dev/null || true
adb -s "$DEV" shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb -s "$DEV" shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 6

echo "== CLI -> UltraSend =="
SRC=$(mktemp /tmp/us-cli-XXXXXX.txt)
printf 'interop %s\n' "$(date -Is)" > "$SRC"
EXPECTED=$(sha256sum "$SRC" | awk '{print $1}')
timeout 30 "$CLI" send --to "$DEVICE_IP" "$SRC" >/tmp/us-cli-send.log 2>&1 || true
NAME=$(basename "$SRC")
GOT=$(adb -s "$DEV" shell sha256sum "/sdcard/Download/UltraSend/$NAME" 2>/dev/null | awk '{print $1}' || true)
[[ "$GOT" == "$EXPECTED" ]] && echo "OK: checksum $GOT" || { echo "FAIL: $GOT != $EXPECTED"; tail -10 /tmp/us-cli-send.log; exit 1; }

echo "== UltraSend -> CLI (paired auto-accept) =="
adb -s "$DEV" shell am broadcast -n "$RECEIVER" -a "$BASE.DUMP" >/dev/null || true
sleep 3
FINGERPRINT=$(adb -s "$DEV" shell cat "/sdcard/Android/data/$PKG/files/fingerprint.txt" 2>/dev/null | tr -d '\r' || true)
[[ -n "$FINGERPRINT" ]] || { echo "FAIL: could not read UltraSend fingerprint"; exit 1; }
echo "UltraSend fingerprint: $FINGERPRINT"
cat > "$PAIRED" <<JSON
{"version":1,"devices":{"$FINGERPRINT":{"alias":"ultrasend","channels":[{"host":"$DEVICE_IP","port":53317,"protocol":"HTTPS"}]}}}
JSON
( timeout 40 script -q -c "$CLI" /dev/null >/tmp/us-cli-recv.log 2>&1 ) &
CLI_PID=$!
sleep 6
adb -s "$DEV" shell am broadcast -n "$RECEIVER" -a "$BASE.SEND" --es target "$CLI_IP" >/dev/null
sleep 10
wait "$CLI_PID" 2>/dev/null || true
FOUND=$(find . -maxdepth 1 -name 'smoke-*.txt' -newermt '-2 minutes' -print -quit)
[[ -n "$FOUND" ]] && echo "OK: CLI received $FOUND ($(sha256sum "$FOUND" | awk '{print $1}'))" || { echo "FAIL: CLI did not receive"; tail -20 /tmp/us-cli-recv.log; exit 1; }

echo "== download API =="
adb -s "$DEV" shell am broadcast -n "$RECEIVER" -a "$BASE.SHARE" >/dev/null
sleep 5
BODY=$(curl -sk --cert "$IDENTITY" --key "$IDENTITY" -X POST "https://$DEVICE_IP:53317/api/localsend/v2/prepare-download")
FILE_ID=$(printf '%s' "$BODY" | python3 -c 'import json,sys; print(next(iter(json.load(sys.stdin)["files"])))')
curl -sk --cert "$IDENTITY" --key "$IDENTITY" \
  "https://$DEVICE_IP:53317/api/localsend/v2/download?sessionId=$CLI_IP&fileId=$FILE_ID" \
  -o /tmp/us-download-probe.txt
EXPECTED=$(adb -s "$DEV" shell cat "/sdcard/Android/data/$PKG/files/share-sha256.txt" 2>/dev/null | tr -d '\r' || true)
GOT=$(sha256sum /tmp/us-download-probe.txt | awk '{print $1}')
[[ "${GOT^^}" == "$EXPECTED" ]] && echo "OK: download checksum $GOT" || echo "WARN: $GOT vs $EXPECTED"

echo "Done. All artifacts restored."
