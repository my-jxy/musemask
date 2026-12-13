#!/bin/bash
# MuseMask borrow-20261214 verification (run ON the company PC).
# Covers: MediaDrm Widevine L1 spoof + proxy-trace hiding (vpn switch),
# plus regression of the original seven profile groups.
# Phases: baseline (module disabled, global proxy planted)
#         enabled  (module on, global proxy planted)
#         vpn      (module on + DummyVpnService running)
# Evidence lands in ~/musemask/evidence/borrow-20261214-* and
# /tmp/musemask-borrow/result-borrow.txt
exec > /tmp/musemask-borrow-run.log 2>&1
set -x
ADB=~/android-sdk/platform-tools/adb
S="-s emulator-5554"
WORK=/tmp/musemask-borrow
mkdir -p "$WORK" ~/musemask/evidence
cd "$WORK"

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
  sleep 12
  $ADB $S logcat -d > "logcat-full-$TAG.txt" 2>&1
  grep -E "MUSKTEST|AndroidRuntime|FATAL" "logcat-full-$TAG.txt" > "logcat-$TAG.txt" 2>&1
  $ADB $S exec-out screencap -p > "shot-$TAG.png" 2>/dev/null
  cp "logcat-$TAG.txt" ~/musemask/evidence/borrow-20261214-logcat-$TAG.txt
  cp "shot-$TAG.png" ~/musemask/evidence/borrow-20261214-shot-$TAG.png
}

grant_perms() {
  $ADB $S shell pm grant com.an.musemask.test android.permission.ACCESS_FINE_LOCATION
  $ADB $S shell pm grant com.an.musemask.test android.permission.READ_PHONE_STATE
  $ADB $S emu geo fix 116.397 39.908
}

# --- build (canonical gradle build on this PC) ---
cd ~/musemask
JAVA_HOME=$HOME/jdk21 ANDROID_HOME=$HOME/android-sdk ./gradlew :app:assembleDebug :testapp:assembleDebug > "$WORK/build.log" 2>&1
if [ $? -ne 0 ]; then echo "BUILD-FAIL" > "$WORK/result-borrow.txt"; tail -30 "$WORK/build.log"; exit 1; fi
cd "$WORK"

# --- emulator ---
if ! $ADB devices | grep -q "emulator-5554.*device"; then
  AVD=avd35
  ~/android-sdk/emulator/emulator -list-avds | grep -qx avd35 || AVD=$(~/android-sdk/emulator/emulator -list-avds | head -1)
  echo "using AVD=$AVD" > avd.txt
  nohup ~/android-sdk/emulator/emulator -avd "$AVD" -ramdisk /tmp/lsp2test/ramdisk-magisk.img \
    -no-window -no-audio -no-boot-anim -no-snapshot -writable-system \
    -memory 2048 -cores 2 -port 5554 > emu.log 2>&1 &
  sleep 10
fi
wait_boot || { echo "BOOT-FAIL" > result-borrow.txt; exit 1; }
$ADB $S root; sleep 3
$ADB $S shell "ls /data/adb/modules/ 2>/dev/null" > modules.txt 2>&1
cat modules.txt

# --- install (uninstall first: signature may differ from cloud-built APK) ---
$ADB $S uninstall com.an.musemask >/dev/null 2>&1
$ADB $S uninstall com.an.musemask.test >/dev/null 2>&1
$ADB $S install ~/musemask/app/build/outputs/apk/debug/app-debug.apk
$ADB $S install ~/musemask/testapp/build/outputs/apk/debug/testapp-debug.apk
grant_perms

# --- phase A: baseline, module disabled, global proxy planted ---
$ADB $S shell settings put global http_proxy 10.0.0.99:8080
collect borrow-baseline
$ADB $S shell settings put global http_proxy :0

# --- enable module ---
# Prefer Vector CLI if the installed Vector build ships one; else
# LSPosed lspctl; else fall back to manager-UI taps; if none work,
# stop with evidence instead of guessing.
ENABLED=0
if $ADB $S shell "ls /data/adb/modules/zygisk_vector/ 2>/dev/null" | grep -q .; then
  $ADB $S shell "ls /data/adb/modules/zygisk_vector/" > vector-dir.txt 2>&1
  for CLI in vectord vector-cli vectorctl; do
    if $ADB $S shell "test -x /data/adb/modules/zygisk_vector/$CLI && echo yes" | grep -q yes; then
      $ADB $S shell "/data/adb/modules/zygisk_vector/$CLI --help" > "vector-$CLI-help.txt" 2>&1
    fi
  done
fi
if [ $ENABLED -eq 0 ] && $ADB $S shell "test -f /data/adb/modules/zygisk_lsposed/lspctl && echo yes" | grep -q yes; then
  echo "LSPosed present; module enable must go through manager UI (DB edits are overwritten by the daemon WAL, see report.md)" > enable-note.txt
fi
# Manager UI route (works for LSPosed manager and Vector manager:
# open Modules tab, tap the module, flip the enable switch, tick
# the test app in scope). Every step dumps UI text for the record.
python3 - << 'PYEOF' > enable-ui.log 2>&1
import re, subprocess, time
ADB = "/home/bxn/android-sdk/platform-tools/adb"
S = ["-s", "emulator-5554"]
def sh(*a): return subprocess.run([ADB]+S+list(a), capture_output=True, text=True).stdout
def dump():
    sh("shell","uiautomator","dump","/sdcard/ui.xml")
    subprocess.run([ADB]+S+["pull","/sdcard/ui.xml","ui-cur.xml"], capture_output=True)
    try: return open("ui-cur.xml", encoding="utf-8").read()
    except Exception: return ""
def tap_text(xml, text):
    m = re.search(r'text="'+re.escape(text)+r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
    if not m: print("NOT FOUND:", text); return False
    x=(int(m.group(1))+int(m.group(3)))//2; y=(int(m.group(2))+int(m.group(4)))//2
    sh("shell","input","tap",str(x),str(y)); print("tapped",text,x,y); return True
def texts(xml): return re.findall(r'text="([^"]+)"', xml)
# launch whichever manager exists
for pkg in ["org.matrix.vector.manager", "org.lsposed.manager"]:
    out = sh("shell","monkey","-p",pkg,"-c","android.intent.category.LAUNCHER","1")
    time.sleep(4)
    xml = dump()
    if "Modules" in xml or "模块" in xml:
        print("manager open:", pkg); break
    print("manager not open:", pkg, texts(xml)[:8])
else:
    print("NO MANAGER OPENED")
xml = dump(); print("screen:", texts(xml)[:20])
tap_text(xml, "Modules") or tap_text(xml, "模块")
time.sleep(3); xml = dump(); print("modules screen:", texts(xml)[:30])
tap_text(xml, "MuseMask") or tap_text(xml, "musemask") or tap_text(xml, "com.an.musemask")
time.sleep(3); xml = dump(); print("module screen:", texts(xml)[:30])
# enable switch: tap first Switch/CheckBox bounds
m = re.search(r'class="android\.widget\.(Switch|CheckBox)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"[^>]*checked="false"', xml)
if m:
    x=(int(m.group(2))+int(m.group(4)))//2; y=(int(m.group(3))+int(m.group(5)))//2
    sh("shell","input","tap",str(x),str(y)); print("enable switch tapped", x, y)
else:
    print("enable switch not found or already on")
time.sleep(3); xml = dump(); print("after enable:", texts(xml)[:30])
# scope: tick the test app if listed
if tap_text(xml, "MuseMask Test") or tap_text(xml, "com.an.musemask.test"):
    print("scope row tapped")
time.sleep(2); xml = dump(); print("final screen:", texts(xml)[:30])
open("enable-final-ui.xml","w",encoding="utf-8").write(xml)
print("ENABLE-UI-DONE")
PYEOF
cat enable-ui.log

$ADB $S reboot; sleep 10
wait_boot || { echo "REBOOT-FAIL" > result-borrow.txt; exit 1; }
$ADB $S root; sleep 3
grant_perms

# --- phase B: enabled, global proxy planted ---
$ADB $S shell settings put global http_proxy 10.0.0.99:8080
collect borrow-enabled
$ADB $S shell settings put global http_proxy :0

# --- phase C: enabled + dummy VPN ---
$ADB $S shell am start -W -n com.an.musemask.test/.MainActivity --ez startvpn true
sleep 4
$ADB $S shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
$ADB $S pull /sdcard/ui.xml ui-vpn.xml >/dev/null 2>&1
python3 - << 'PYEOF'
import re, subprocess
ADB="/home/bxn/android-sdk/platform-tools/adb"; S=["-s","emulator-5554"]
xml=open("ui-vpn.xml",encoding="utf-8").read()
for label in ["OK","确定","Allow","允许"]:
    m=re.search(r'text="'+label+r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',xml)
    if m:
        x=(int(m.group(1))+int(m.group(3)))//2; y=(int(m.group(2))+int(m.group(4)))//2
        subprocess.run([ADB]+S+["shell","input","tap",str(x),str(y)]); print("consent tapped",label); break
else:
    print("no consent dialog (VPN may already be authorized)")
PYEOF
sleep 5
collect borrow-vpn

# --- framework log: hook failures ---
$ADB $S logcat -d > logcat-all.txt 2>&1
grep -E "MuseMask hook (ok|failed)" logcat-all.txt | sort | uniq -c > hook-summary.txt 2>&1
for d in /data/adb/lspd/log /data/adb/vector/log; do
  $ADB $S shell "ls -t $d/*.log 2>/dev/null | head -1" > vlogname.txt 2>&1
  VLOG=$(cat vlogname.txt | tr -d '\r')
  if [ -n "$VLOG" ]; then
    $ADB $S shell "grep -E 'MuseMask|musemask' $VLOG | head -80" > framework-log.txt 2>&1
    break
  fi
done

# --- assertions ---
python3 - << 'PYEOF' > assertions.txt 2>&1
def read(tag):
    try: return open(f"logcat-{tag}.txt", encoding="utf-8", errors="replace").read()
    except Exception: return ""
base, en, vpn = read("borrow-baseline"), read("borrow-enabled"), read("borrow-vpn")
def chk(name, cond, detail=""):
    print(("PASS " if cond else "FAIL ") + name + (" | " + detail if detail else ""))
chk("baseline mediadrm not L1", "mediadrm_securityLevel=L1" not in base)
chk("enabled mediadrm L1", "mediadrm_securityLevel=L1" in en)
chk("enabled mediadrm hdcp", "mediadrm_hdcpLevel=HDCP_V2_2" in en)
chk("enabled deviceUniqueId present", "mediadrm_deviceUniqueId=" in en and "len=32" in en)
chk("baseline planted httpProxyProp visible", "httpProxyProp=10.0.0.99" in base)
chk("enabled httpProxyProp hidden", "httpProxyProp=null" in en)
chk("enabled httpsProxyProp hidden", "httpsProxyProp=null" in en)
chk("enabled socksProxyProp hidden", "socksProxyProp=null" in en)
chk("enabled proxySelector direct", "proxySelector=[DIRECT]" in en)
chk("enabled defaultProxy null", "defaultProxy=null" in en)
chk("enabled linkHttpProxy null", "linkHttpProxy=null" in en)
chk("regression Whittier", "33.9" in en and "-118.0" in en)
chk("regression tz", "timeZone=America/Los_Angeles" in en)
chk("regression sim", "simOperator=310410" in en)
chk("regression interfaces", "interfaces=lo,wlan0" in en)
chk("regression model", "device.MODEL=Pixel 9 Pro" in en)
chk("vpn phase no transport flag", "hasTransportVPN=false" in vpn)
chk("vpn phase interfaces clean", "interfaces=lo,wlan0" in vpn)
chk("no FATAL in enabled", "FATAL" not in en)
PYEOF
cat assertions.txt

{
  echo "=== modules ==="; cat modules.txt
  echo "=== enable UI log ==="; cat enable-ui.log
  echo "=== hook summary ==="; cat hook-summary.txt
  echo "=== framework log ==="; cat framework-log.txt 2>/dev/null
  echo "=== BASELINE ==="; cat logcat-borrow-baseline.txt
  echo "=== ENABLED ==="; cat logcat-borrow-enabled.txt
  echo "=== ENABLED + VPN ==="; cat logcat-borrow-vpn.txt
  echo "=== ASSERTIONS ==="; cat assertions.txt
  echo "BORROW-TEST-DONE"
} > result-borrow.txt
cp result-borrow.txt ~/musemask/evidence/borrow-20261214-result.txt
echo DONE
