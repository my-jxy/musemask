import re, subprocess, sys, time

import os
ADB = os.path.expanduser("~/android-sdk/platform-tools/adb")
S = ["-s", "emulator-5554"]

def dump():
    subprocess.run([ADB] + S + ["shell", "uiautomator", "dump", "/sdcard/ui.xml"],
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    subprocess.run([ADB] + S + ["pull", "/sdcard/ui.xml", "/tmp/mgr-ui.xml"],
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    return open("/tmp/mgr-ui.xml", encoding="utf-8").read()

def tap_text(xml, text):
    m = re.search(r'text="' + re.escape(text) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
    if not m:
        print("NOT FOUND:", text)
        return False
    x = (int(m.group(1)) + int(m.group(3))) // 2
    y = (int(m.group(2)) + int(m.group(4))) // 2
    subprocess.run([ADB] + S + ["shell", "input", "tap", str(x), str(y)])
    print("tapped", text, x, y)
    return True

def texts(xml):
    return re.findall(r'text="([^"]+)"', xml)

xml = dump()
if tap_text(xml, "Modules"):
    time.sleep(4)
    xml = dump()
    print("\n".join(texts(xml)))
    open("/tmp/mgr-modules.xml", "w", encoding="utf-8").write(xml)
