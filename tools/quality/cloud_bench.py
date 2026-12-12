"""Run once from repository root with only the reviewed public corpus. Never log HTTP bodies/errors."""
import csv, io, json, logging, subprocess, time, sys
from pathlib import Path
import requests
from PIL import Image

logging.disable(logging.CRITICAL)
if subprocess.run(["git","check-ignore","-q",".env"]).returncode or subprocess.check_output(["git","ls-files","--",".env"]):
    sys.exit("Refusing to read unprotected .env")
keys = {}
for row in Path(".env").read_text(encoding="utf-8-sig").splitlines():
    name, _, value = row.partition("=")
    keys[name.strip()] = value.strip().strip("\"'")
out = Path("dist/hybrid")
out.mkdir(parents=True, exist_ok=True)
session = requests.Session()
session.trust_env = False

def call(name, method, url, **args):
    file = out / (name+".json")
    if file.exists():
        return json.loads(file.read_text(encoding="utf8"))
    start = time.monotonic()
    try:
        r = session.request(method,url,timeout=(6,35),allow_redirects=False,**args)
        print(name,r.status_code,round(time.monotonic()-start,2),flush=True)
        if r.status_code != 200:
            return
        obj = r.json()
        if "usage" in name:
            obj = {k:v for k,v in obj.items() if k in ["character_count","character_limit","api_key_character_limit","api_key_character_count"]}
            print(obj,flush=True)
        elif name.startswith("ocr") and (obj.get("IsErroredOnProcessing") or not obj.get("ParsedResults")):
            print("provider error",obj.get("OCRExitCode"),flush=True)
            return
        obj["elapsed_ms"] = round((time.monotonic()-start)*1000)
        data = json.dumps(obj,ensure_ascii=False)
        if any(keys.get(k) and keys[k] in data for k in ("DEEPL_API_KEY","OCR_SPACE_API_KEY")):
            return
        file.write_text(data,encoding="utf8")
        return obj
    except Exception as exc:
        print(name,type(exc).__name__,flush=True)

if "--ligature" in sys.argv:
    from PIL import ImageDraw, ImageFont
    im = Image.new("RGB",(650,310),"white")
    draw = ImageDraw.Draw(im)
    for i, size in enumerate((16,22,32)):
        for j, font in enumerate(("arial.ttf","ariali.ttf")):
            draw.text((20,8+50*(2*i+j)),"Si ça vous chante. Mon cœur bat vite.",fill="black",
                      font=ImageFont.truetype(font,size))
    buf=io.BytesIO()
    im.save(buf,"JPEG",quality=94)
    call("ligature","POST","https://api.ocr.space/parse/image",headers={"apikey":keys["OCR_SPACE_API_KEY"]},
         data=dict(OCREngine="2",language="auto",isOverlayRequired="true"),files={"file":("page.jpg",buf.getvalue(),"image/jpeg")})
    sys.exit()

key = keys.get("DEEPL_API_KEY")
if key:
    headers = {"Authorization":"DeepL-Auth-Key "+key}
    base="https://api-free.deepl.com/v2/"
    usage=call("usage","GET",base+"usage",headers=headers)
    if usage and usage.get("character_limit",0)-usage["character_count"] > 4000:
        rows=[r[1] for r in csv.reader(open("app/src/androidTest/assets/m21-corpus.tsv",encoding="utf8"),delimiter="\t")]
        rows+=["Si ça vous chante.","Si ga vous chante.","Mon cœur bat vite."]
        actual=json.loads(Path("dist/core/physical-final/chain.json").read_text(encoding="utf8"))["real"]["fr"]
        assert actual.startswith("Oh zut, je me suis") and len(rows)==49
        call("deepl","POST",base+"translate",headers=headers,json=dict(text=rows+[actual],source_lang="FR",target_lang="AR",show_billed_characters=True))
        call("usage_after","GET",base+"usage",headers=headers)
else:
    print("DeepL missing")
lab=Path(".gradle/ocr-lab")
key=keys.get("OCR_SPACE_API_KEY")
if key:
    for engine in (2,3):
        for page in json.loads((lab/"labels.json").read_text(encoding="utf8")):
            stem=page["id"]
            assert stem in {f"{ep}p{i:02}" for ep in ("e06","e23","g1") for i in range(1,8)}
            x,y,r,b=page["art"]
            im=Image.open(next((lab/"originals").glob(stem+".*"))).convert("RGB").resize((r-x,b-y))
            buf=io.BytesIO()
            im.save(buf,"JPEG",quality=94)
            assert buf.tell()<1000000
            obj=call(f"ocr{engine}-{stem}","POST","https://api.ocr.space/parse/image",headers={"apikey":key},
                data=dict(OCREngine=str(engine),language="auto",isOverlayRequired="true"),files={"file":("page.jpg",buf.getvalue(),"image/jpeg")})
            if not obj:
                break
            lines=obj["ParsedResults"][0].get("TextOverlay",{}).get("Lines",[])
            if not lines:
                print("Missing geometry")
                break
else:
    print("OCR.space missing")
