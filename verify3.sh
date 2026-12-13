#!/bin/bash
exec > /tmp/musemask-test/run3.log 2>&1
set -x
ADB=~/android-sdk/platform-tools/adb
S="-s emulator-5554"
cd /tmp/musemask-test

collect() {
  TAG=$1
  $ADB $S shell am force-stop com.an.musemask.test
  sleep 2
  $ADB $S logcat -c
  $ADB $S shell am start -W -n com.an.musemask.test/.MainActivity
  sleep 10
  $ADB $S logcat -d > "logcat-full-$TAG.txt" 2>&1
  grep -E "MUSKTEST|AndroidRuntime|FATAL" "logcat-full-$TAG.txt" > "logcat-$TAG.txt" 2>&1
  $ADB $S exec-out screencap -p > "shot-$TAG.png" 2>/dev/null
}

$ADB $S emu geo fix 116.397 39.908
$ADB $S shell pm grant com.an.musemask.test android.permission.ACCESS_FINE_LOCATION
$ADB $S shell pm grant com.an.musemask.test android.permission.READ_PHONE_STATE
collect enabled3

$ADB $S shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
$ADB $S pull /sdcard/ui.xml ui1.xml >/dev/null 2>&1
python3 - << 'PYEOF'
import re
xml = open('ui1.xml', encoding='utf-8').read()
m = re.search(r'text="Start dummy VPN"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
if m:
    x = (int(m.group(1)) + int(m.group(3))) // 2
    y = (int(m.group(2)) + int(m.group(4))) // 2
    open('tap-vpn.txt', 'w').write(f"{x} {y}")
    print("tap", x, y)
else:
    print("VPN button not found")
PYEOF
if [ -f tap-vpn.txt ]; then
  read X Y < tap-vpn.txt
  $ADB $S shell input tap $X $Y
  sleep 3
  $ADB $S shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  $ADB $S pull /sdcard/ui.xml ui2.xml >/dev/null 2>&1
  python3 - << 'PYEOF'
import re
xml = open('ui2.xml', encoding='utf-8').read()
for label in ['OK', '确定', 'Allow', '允许']:
    m = re.search(r'text="' + label + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
    if m:
        x = (int(m.group(1)) + int(m.group(3))) // 2
        y = (int(m.group(2)) + int(m.group(4))) // 2
        open('tap-ok.txt', 'w').write(f"{x} {y}")
        print("ok tap", x, y)
        break
else:
    print("consent button not found")
PYEOF
  if [ -f tap-ok.txt ]; then
    read X Y < tap-ok.txt
    $ADB $S shell input tap $X $Y
    sleep 4
  fi
fi
collect vpn3

$ADB $S shell "grep -h -E 'MuseMask|musemask' /data/adb/lspd/log/verbose_*.log 2>/dev/null | tail -60" > framework-log3.txt 2>&1

{
  echo "=== ENABLED round3 (manager-enabled) ==="; cat logcat-enabled3.txt
  echo "=== ENABLED + dummy VPN round3 ==="; cat logcat-vpn3.txt
  echo "=== framework log MuseMask ==="; cat framework-log3.txt
  echo "TEST3-DONE"
} > result3.txt
echo DONE3
