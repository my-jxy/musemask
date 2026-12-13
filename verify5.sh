#!/bin/bash
exec > /tmp/musemask-test/run5.log 2>&1
set -x
ADB=~/android-sdk/platform-tools/adb
S="-s emulator-5554"
cd /tmp/musemask-test

tap_text() {
  LABEL=$1
  $ADB $S shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  $ADB $S pull /sdcard/ui.xml ui-tap.xml >/dev/null 2>&1
  python3 - "$LABEL" << 'PYEOF'
import re, sys
label = sys.argv[1]
xml = open('ui-tap.xml', encoding='utf-8').read()
m = re.search(r'text="' + re.escape(label) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
if m:
    x = (int(m.group(1)) + int(m.group(3))) // 2
    y = (int(m.group(2)) + int(m.group(4))) // 2
    open('tap.txt', 'w').write(f"{x} {y}")
    print("tap", label, x, y)
else:
    print("not found:", label, re.findall(r'text="([^"]+)"', xml)[:15])
PYEOF
  if [ -f tap.txt ]; then
    read X Y < tap.txt
    rm -f tap.txt
    $ADB $S shell input tap $X $Y
  fi
}

grab() {
  TAG=$1
  $ADB $S logcat -d > "logcat-full-$TAG.txt" 2>&1
  grep -E "MUSKTEST|AndroidRuntime|FATAL" "logcat-full-$TAG.txt" > "logcat-$TAG.txt" 2>&1
  $ADB $S exec-out screencap -p > "shot-$TAG.png" 2>/dev/null
}

$ADB $S install -r ~/musemask/app/build/outputs/apk/debug/app-debug.apk
$ADB $S shell am force-stop com.an.musemask.test
sleep 2
$ADB $S logcat -c
$ADB $S shell am start -W -n com.an.musemask.test/.MainActivity --ez startvpn true
sleep 4
tap_text OK
tap_text "START DUMMY VPN"
sleep 5
$ADB $S shell "dumpsys connectivity | grep -E 'NetworkAgentInfo' | grep -oE 'ni\\{[^}]+\\}|Transports: [A-Z|]+' | head -6" > vpn-state5.txt 2>&1
$ADB $S logcat -c
tap_text "REFRESH READINGS"
sleep 12
grab vpn5

$ADB $S shell "grep -h -E 'MuseMask' /data/adb/lspd/log/verbose_*.log 2>/dev/null | tail -40" > framework-log5.txt 2>&1

{
  echo "=== vpn state (dumpsys agents) ==="; cat vpn-state5.txt
  echo "=== ENABLED + dummy VPN v1.2 ==="; cat logcat-vpn5.txt
  echo "=== framework log tail ==="; cat framework-log5.txt
  echo "TEST5-DONE"
} > result5.txt
echo DONE5
