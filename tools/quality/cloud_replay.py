"""Send cached public OCR responses only to the explicitly selected development emulator."""
import json, subprocess, sys
from pathlib import Path
assert sys.argv[1].startswith("emulator-")
adb = ["adb","-s",sys.argv[1],"shell","-T","run-as","com.abdellahgo.manhwalens"]
subprocess.run(adb+["mkdir","-p","files/hybrid"],check=True)
out=Path("dist/hybrid")
for page in json.loads((out/"labels2.json").read_text()):
    file = out/f"ocr2-{page['id']}.json"
    data=json.loads(file.read_text(encoding="utf8"))
    x,y,r,b=page["art"]
    replay=dict(OCRExitCode=data["OCRExitCode"],ParsedResults=data["ParsedResults"],width=r-x,height=b-y)
    subprocess.run(adb+["sh","-c",f"'cat > files/hybrid/{file.name}'"],input=json.dumps(replay).encode(),check=True)
