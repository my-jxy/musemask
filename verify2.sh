#!/bin/bash
# MuseMask verify round 2: register module in modules table, then collect
exec > /tmp/musemask-test/run2.log 2>&1
set -x
ADB=~/android-sdk/platform-tools/adb
S="-s emulator-5554"
cd /tmp/musemask-test

wait_boot() {
  for i in $(seq 1 60); do
    B=$($ADB $S shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')
    [ "$B" = "1" ] && return 0
    sleep 6
  done
  return 1
}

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

if ! $ADB devices | grep -q "emulator-5554.*device"; then
  nohup ~/android-sdk/emulator/emulator -avd avd35 -ramdisk /tmp/lsp2test/ramdisk-magisk.img \
    -no-window -no-audio -no-boot-anim -no-snapshot -writable-system \
    -memory 2048 -cores 2 -port 5554 > emu2.log 2>&1 &
  sleep 10
fi
wait_boot || { echo "BOOT-FAIL" > result2.txt; exit 1; }
$ADB $S root
sleep 3

$ADB $S install -r ~/musemask/testapp/build/outputs/apk/debug/testapp-debug.apk
APKPATH=$($ADB $S shell pm path com.an.musemask | tr -d '\r' | sed 's/package://')
echo "musemask apk: $APKPATH" > apkpath.txt

$ADB $S pull /data/adb/lspd/config/modules_config.db mc2.db
python3 - << PYEOF > dbedit2.log 2>&1
import sqlite3
con = sqlite3.connect('mc2.db')
cur = con.cursor()
apk = open('apkpath.txt').read().split(':',1)[1].strip()
print("apk path:", apk)
cur.execute("INSERT OR REPLACE INTO modules (module_pkg_name, apk_path) VALUES ('com.an.musemask', ?)", (apk,))
cur.execute("INSERT OR REPLACE INTO modules_state (module_pkg_name, user_id, enabled, scope_request_blocked) VALUES ('com.an.musemask', 0, 1, 0)")
cur.execute("DELETE FROM scope WHERE module_pkg_name='com.an.musemask'")
cur.execute("INSERT INTO scope (module_pkg_name, app_pkg_name, user_id) VALUES ('com.an.musemask','com.an.musemask.test',0)")
con.commit()
for t in ['modules','modules_state','scope']:
    print(t, cur.execute(f"SELECT * FROM {t} WHERE module_pkg_name='com.an.musemask'").fetchall())
con.close()
print("DBEDIT2-DONE")
PYEOF
cat dbedit2.log
$ADB $S push mc2.db /data/adb/lspd/config/modules_config.db
$ADB $S shell chmod 600 /data/adb/lspd/config/modules_config.db

$ADB $S reboot
sleep 10
wait_boot || { echo "REBOOT-FAIL" > result2.txt; exit 1; }
$ADB $S root
sleep 3
$ADB $S shell "sh /data/adb/modules/zygisk_lsposed/lspctl status" > lspctl-2.txt 2>&1
$ADB $S emu geo fix 116.397 39.908
$ADB $S shell pm grant com.an.musemask.test android.permission.ACCESS_FINE_LOCATION
$ADB $S shell pm grant com.an.musemask.test android.permission.READ_PHONE_STATE

collect enabled2

# VPN phase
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
collect vpn2

# framework log: grep all verbose logs for musemask
$ADB $S shell "grep -h -E 'MuseMask|musemask' /data/adb/lspd/log/verbose_*.log 2>/dev/null | tail -80" > framework-log2.txt 2>&1
$ADB $S shell "grep -h 'Loaded module' /data/adb/lspd/log/verbose_*.log 2>/dev/null | tail -20" > loaded-modules.txt 2>&1

{
  echo "=== lspctl after register ==="; cat lspctl-2.txt
  echo "=== DB edit 2 ==="; cat dbedit2.log
  echo "=== ENABLED round2 ==="; cat logcat-enabled2.txt
  echo "=== ENABLED + dummy VPN round2 ==="; cat logcat-vpn2.txt
  echo "=== loaded modules ==="; cat loaded-modules.txt
  echo "=== framework log MuseMask ==="; cat framework-log2.txt
  echo "TEST2-DONE"
} > result2.txt
echo DONE2
