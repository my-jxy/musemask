#!/bin/bash
# MuseMask emulator verification: baseline (module disabled) vs enabled
exec > /tmp/musemask-test/run.log 2>&1
set -x
ADB=~/android-sdk/platform-tools/adb
S="-s emulator-5554"
mkdir -p /tmp/musemask-test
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
  $ADB $S shell pidof com.an.musemask.test > "pid-$TAG.txt" 2>&1
  $ADB $S logcat -d > "logcat-full-$TAG.txt" 2>&1
  grep -E "MUSKTEST|AndroidRuntime|FATAL" "logcat-full-$TAG.txt" > "logcat-$TAG.txt" 2>&1
  $ADB $S exec-out screencap -p > "shot-$TAG.png" 2>/dev/null
}

# --- ensure emulator running ---
if ! $ADB devices | grep -q "emulator-5554"; then
  nohup ~/android-sdk/emulator/emulator -avd avd35 -ramdisk /tmp/lsp2test/ramdisk-magisk.img \
    -no-window -no-audio -no-boot-anim -no-snapshot -writable-system \
    -memory 2048 -cores 2 -port 5554 > emu.log 2>&1 &
  sleep 10
fi
wait_boot || { echo "BOOT-FAIL" > result.txt; exit 1; }
$ADB $S root
sleep 3
$ADB $S shell "sh /data/adb/modules/zygisk_lsposed/lspctl status" > lspctl-0.txt 2>&1

# --- install ---
$ADB $S install -r ~/musemask/app/build/outputs/apk/debug/app-debug.apk
$ADB $S install -r ~/musemask/testapp/build/outputs/apk/debug/testapp-debug.apk
$ADB $S shell pm grant com.an.musemask.test android.permission.ACCESS_FINE_LOCATION
$ADB $S shell pm grant com.an.musemask.test android.permission.READ_PHONE_STATE
$ADB $S emu geo fix 116.397 39.908

# --- phase A: baseline (module not enabled) ---
collect baseline

# --- enable module via DB edit ---
$ADB $S pull /data/adb/lspd/config/modules_config.db mc.db
python3 - << 'PYEOF' > dbedit.log 2>&1
import sqlite3
con = sqlite3.connect('mc.db')
cur = con.cursor()
tables = [r[0] for r in cur.execute("SELECT name FROM sqlite_master WHERE type='table'")]
print("tables:", tables)
for t in tables:
    cols = [r[1] for r in cur.execute(f"PRAGMA table_info({t})")]
    print(t, cols)
    try:
        rows = cur.execute(f"SELECT * FROM {t}").fetchall()
        for r in rows:
            print(" ", r)
    except Exception as e:
        print("  err", e)
# enable module
try:
    cur.execute("UPDATE modules_state SET enabled=1 WHERE module_pkg_name='com.an.musemask'")
    print("modules_state updated:", cur.rowcount)
    if cur.rowcount == 0:
        cur.execute("INSERT INTO modules_state (module_pkg_name, user_id, enabled) VALUES ('com.an.musemask', 0, 1)")
        print("modules_state inserted")
except Exception as e:
    print("modules_state err:", e)
try:
    cur.execute("DELETE FROM scope WHERE module_pkg_name='com.an.musemask'")
    cur.execute("INSERT INTO scope (module_pkg_name, app_pkg_name, user_id) VALUES ('com.an.musemask','com.an.musemask.test',0)")
    print("scope inserted")
except Exception as e:
    print("scope err:", e)
con.commit()
con.close()
print("DBEDIT-DONE")
PYEOF
cat dbedit.log
$ADB $S push mc.db /data/adb/lspd/config/modules_config.db
$ADB $S shell chmod 600 /data/adb/lspd/config/modules_config.db

# --- reboot to apply ---
$ADB $S reboot
sleep 10
wait_boot || { echo "REBOOT-FAIL" > result.txt; exit 1; }
$ADB $S root
sleep 3
$ADB $S shell "sh /data/adb/modules/zygisk_lsposed/lspctl status" > lspctl-1.txt 2>&1
$ADB $S emu geo fix 116.397 39.908
$ADB $S shell pm grant com.an.musemask.test android.permission.ACCESS_FINE_LOCATION
$ADB $S shell pm grant com.an.musemask.test android.permission.READ_PHONE_STATE

# --- phase B: module enabled ---
collect enabled

# --- phase C: dummy VPN on, module enabled ---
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
collect vpn

# --- framework log evidence ---
$ADB $S shell "ls -t /data/adb/lspd/log/verbose_*.log | head -1" > vlogname.txt 2>&1
VLOG=$(cat vlogname.txt | tr -d '\r')
$ADB $S shell "grep -E 'MuseMask|musemask' $VLOG | head -60" > framework-log.txt 2>&1

# --- assemble result ---
{
  echo "=== lspctl before ==="; cat lspctl-0.txt
  echo "=== lspctl after enable ==="; cat lspctl-1.txt
  echo "=== DB edit ==="; cat dbedit.log
  echo "=== BASELINE (module disabled) ==="; cat logcat-baseline.txt
  echo "=== ENABLED ==="; cat logcat-enabled.txt
  echo "=== ENABLED + dummy VPN ==="; cat logcat-vpn.txt
  echo "=== framework log (MuseMask lines) ==="; cat framework-log.txt
  echo "TEST-DONE"
} > result.txt
echo DONE
