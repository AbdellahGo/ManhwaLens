"""Android 16 English test AVD, 1080x2400 portrait, overlay permission and local models prepared.
Install both debug and androidTest APKs. Run with an explicit emulator serial.
"""
import re
import subprocess as sp
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

serial = sys.argv[1]
if not re.fullmatch(r'emulator-\d+',serial):
    raise SystemExit("Use the development emulator")
app = "com.abdellahgo.manhwalens"
out = Path("dist/reading")
out.mkdir(parents=True,exist_ok=True)


def adb(*args):
    return sp.check_output(["adb","-s",serial,*map(str,args)])


def shell(*args):
    return adb("shell",*args).decode().strip()


def ui():
    path="/data/local/tmp/lens-reading.xml"
    shell("uiautomator","dump",path)
    return ET.fromstring(adb("exec-out","cat",path))


def find(label,timeout=22):
    end=time.monotonic()+timeout
    while time.monotonic()<end:
        try:
            for node in ui().iter("node"):
                if label in (node.get("content-desc"),node.get("text")):
                    return node
        except (ET.ParseError,sp.CalledProcessError):
            pass
    raise AssertionError("Missing "+label)


def box(node):
    return list(map(int,re.findall(r"\d+",node.get("bounds"))))


def tap(label):
    node=find(label)
    assert node.get("enabled")=="true",label
    l,t,r,b=box(node)
    shell("input","tap",(l+r)//2,(t+b)//2)


def shot(name):
    if "--shots" in sys.argv:
        time.sleep(.5)
        (out/(name+".png")).write_bytes(adb("exec-out","screencap","-p"))


def scans():
    return [s for s in adb("logcat","-d","--pid="+pid,"-s","ManhwaScan:I").decode().splitlines() if "cards=" in s]


shell("am","start","-W","-n",app+"/.MainActivity")
find("Enable scanner")
shot("home")
tap("Learning settings")
find("Allow cloud OCR")
checks=[n.get("checked") for n in ui().iter("node") if n.get("checkable")=="true"]
assert checks[:2]==["false","false"], "Only use local fixture settings"
tap("Close")
tap("Enable scanner")
find("Stop scanner")
pid=shell("pidof",app)
shell("am","start","-W","-f","0x10008000","-n",app+".test/"+app+".ocr.ComicFixtureActivity","--ez","learning","true")
windows=shell("dumpsys","window","windows")
frame=re.search(r"Window\{[^}]+ u0 Manhwa Lens\}.*?(?:frame|mFrame)=\[(\d+),(\d+)\]\[(\d+),(\d+)\]",windows,re.S)
l,t,r,b=map(int,frame.groups())
shell("input","tap",(l+r)//2,(t+b)//2)
find("Scan all")
tools=[n for n in ui().iter("node") if n.get("content-desc") in ("Scan all","Select region","Quick settings","Stop scanner","Collapse")]
assert len(tools)==5 and len({box(n)[1] for n in tools})==1
shot("menu")
assert not scans()
tap("Select region")
tap("Share one app")
tap("Share entire screen")
button=next(n for n in ui().iter("node") if n.get("resource-id")=="android:id/button1" and n.get("package")=="com.android.systemui")
tap(button.get("text"))
assert find("Scan region").get("enabled")=="false"
tap("Back")
find("Scan all")
assert not scans()
print("Menu and cancellation passed",flush=True)
tap("Select region")
find("Scan region")
shell("input","swipe",83,411,1000,667,620)
find("Use reading area")
shot("region")
assert not scans()
tap("Use reading area")
find("Edit dialogue")
assert len(scans())==1 and "source=1080x2400" not in scans()[0]
tap("Translate dialogue")
find("ML Kit")
shot("results")
tap("Quick settings")
find("French voice")
shot("quick")
tap("Back")
find("ML Kit")
tap("Edit dialogue")
find("Save")
shell("input","keyevent","KEYCODE_MOVE_END")
shell("input","text","Test")
tap("Save")
tap("Quick settings")
tap("Back")
assert any("Test" in n.get("text","") for n in ui().iter("node"))
assert len(scans())==1
print("Crop and navigation passed",flush=True)
tap("Scan all")
find("6 shown · 5 hidden")
shot("full")
assert len(scans())==2 and "source=1080x2400" in scans()[1]
tap("Scan saved area")
find("1 shown · 0 hidden")
assert len(scans())==3 and scans()[0].split("source=")[1]==scans()[2].split("source=")[1]
tap("Back")
tap("Stop scanner")
time.sleep(1)
assert "null" in shell("dumpsys","media_projection")
print("Full, saved and stop passed")
