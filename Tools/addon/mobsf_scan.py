#!/usr/bin/env python3
"""Upload the APK to a local MobSF (Docker) and print its high and warning findings.
Writes mobsf-report.json and mobsf-scorecard.json. Never fails the build.
Usage: mobsf_scan.py APK  (MOBSF_API_KEY in the environment)"""
import json, os, sys, time, urllib.request, urllib.parse, uuid

URL = "http://127.0.0.1:8000"
KEY = os.environ["MOBSF_API_KEY"]

def post(path, data=None, body=None, ctype=None, timeout=3600):
    if body is None:
        body = urllib.parse.urlencode(data or {}).encode()
        ctype = "application/x-www-form-urlencoded"
    req = urllib.request.Request(URL + path, data=body, headers={"Authorization": KEY, "Content-Type": ctype})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.loads(r.read())

for _ in range(90):
    try:
        urllib.request.urlopen(URL + "/api_docs", timeout=5)
        break
    except urllib.error.HTTPError:
        break  # it answered (even 401/404 means it is up)
    except Exception:
        time.sleep(5)

apk = sys.argv[1]
b = uuid.uuid4().hex
body = (f"--{b}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"app.apk\"\r\n"
        "Content-Type: application/octet-stream\r\n\r\n").encode() + open(apk, "rb").read() + f"\r\n--{b}--\r\n".encode()
try:
    up = post("/api/v1/upload", body=body, ctype="multipart/form-data; boundary=" + b, timeout=600)
    h = up["hash"]
    post("/api/v1/scan", {"hash": h})
    card = post("/api/v1/scorecard", {"hash": h})
    json.dump(card, open("mobsf-scorecard.json", "w"), indent=1)
    json.dump(post("/api/v1/report_json", {"hash": h}), open("mobsf-report.json", "w"))
except Exception as e:
    print("::warning::MobSF scan did not finish:", e)
    sys.exit(0)

print("security score:", card.get("security_score"))
for level in ("high", "warning"):
    items = card.get(level) or []
    print(f"== {level}: {len(items)}")
    for it in items:
        print(f"  - {it.get('title')} [{it.get('section')}]")
with open(os.environ.get("GITHUB_STEP_SUMMARY", "/dev/null"), "a") as s:
    s.write(f"MobSF score {card.get('security_score')}, high {len(card.get('high') or [])}, warning {len(card.get('warning') or [])}\n")
