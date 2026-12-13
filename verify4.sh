#!/bin/bash
exec > /tmp/musemask-test/run4.log 2>&1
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
  sleep 12
  $ADB $S logcat -d > "logcat-full-$TAG.txt" 2>&1
  grep -E "MUSKTEST|AndroidRuntime|FATAL" "logcat-full-$TAG.txt" > "logcat-$TAG.txt" 2>&1
  $ADB $S exec-out screencap -p > "shot-$TAG.png" 2>/dev/null
}

$ADB $S install -r ~/musemask/app/build/outputs/apk/debug/app-debug.apk
$ADB $S install -r ~/musemask/testapp/build/outputs/apk/debug/testapp-debug.apk
$ADB $S shell "sh /data/adb/modules/zygisk_lsposed/lspctl status" > lspctl-4.txt 2>&1
$ADB $S emu geo fix 116.397 39.908
$ADB $S shell pm grant com.an.musemask.test android.permission.ACCESS_FINE_LOCATION
$ADB $S shell pm grant com.an.musemask.test android.permission.READ_PHONE_STATE

collect enabled4

# VPN phase via intent extra
$ADB $S shell am force-stop com.an.musemask.test
sleep 2
$ADB $S shell am start -W -n com.an.musemask.test/.MainActivity --ez startvpn true
sleep 4
$ADB $S shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
$ADB $S pull /sdcard/ui.xml ui-vpn.xml >/dev/null 2>&1
python3 - << 'PYEOF'
import re
xml = open('ui-vpn.xml', encoding='utf-8').read()
for label in ['OK', '确定', 'Allow', '允许']:
    m = re.search(r'text="' + label + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
    if m:
        x = (int(m.group(1)) + int(m.group(3))) // 2
        y = (int(m.group(2)) + int(m.group(4))) // 2
        open('tap-ok.txt', 'w').write(f"{x} {y}")
        print("ok tap", x, y)
        break
else:
    print("consent button not found; texts:", re.findall(r'text="([^"]+)"', xml)[:20])
PYEOF
if [ -f tap-ok.txt ]; then
  read X Y < tap-ok.txt
  $ADB $S shell input tap $X $Y
  sleep 5
fi
$ADB $S shell "dumpsys connectivity | grep -E 'Transports:.*VPN|tun0' | head -3" > vpn-state.txt 2>&1
collect vpn4

$ADB $S shell "grep -h -E 'MuseMask' /data/adb/lspd/log/verbose_*.log 2>/dev/null | tail -80" > framework-log4.txt 2>&1

{
  echo "=== lspctl ==="; cat lspctl-4.txt
  echo "=== ENABLED v1.1 ==="; cat logcat-enabled4.txt
  echo "=== vpn state (dumpsys) ==="; cat vpn-state.txt
  echo "=== ENABLED + dummy VPN v1.1 ==="; cat logcat-vpn4.txt
  echo "=== framework log MuseMask ==="; cat framework-log4.txt
  echo "TEST4-DONE"
} > result4.txt
echo DONE4
