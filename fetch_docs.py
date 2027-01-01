"""Download every bank document through the city API (text and PDF) into ./bank-docs."""
import json, os, pathlib, time, urllib.request

URL = os.environ.get("CITY_URL", "http://localhost:12027").rstrip("/")
KEY = os.environ["CITY_KEY"]
OUT = pathlib.Path("bank-docs")
OUT.mkdir(exist_ok=True)


def get(path):
    time.sleep(0.15)  # the city allows 10 requests a second
    request = urllib.request.Request(URL + path, headers={"Authorization": f"Bearer {KEY}"})
    with urllib.request.urlopen(request, timeout=30) as response:
        return response.read()


documents, path = [], "/v1/documents?limit=50"
while path:
    page = json.loads(get(path))
    documents += page["documents"]
    path = page["next"]

for document in documents:
    if document["attachment"]:
        (OUT / f"{document['id']}.pdf").write_bytes(get(document["attachment"]["url"]))

(OUT / "documents.json").write_text(json.dumps(documents, ensure_ascii=False, indent=1), encoding="utf-8")
print(len(documents), "documents,", sum(1 for d in documents if d["attachment"]), "PDFs saved in", OUT)
