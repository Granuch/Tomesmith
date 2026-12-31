"""Writes the list of translation models that Tomesmith offers, and the page engine that runs them.

Both come from Mozilla, as Firefox uses them (https://github.com/mozilla/translations, MPL-2.0). The app downloads
nothing else and checks every file against the size and SHA-256 written here, so a new engine or model reaches
users only with a new version of the app. Run it again to take newer models:

    python .github/scripts/translation-catalog.py

It writes app/src/main/assets/translator/catalog.json and bergamot-translator.js.
"""
import base64
import hashlib
import json
import os
import urllib.request

SETTINGS = "https://firefox.settings.services.mozilla.com/v1/buckets/main/collections/"
ATTACHMENTS = "https://firefox-settings-attachments.cdn.mozilla.net/"
# The script of the engine that belongs to the WebAssembly part below, as Firefox has it.
SCRIPT = "https://api.github.com/repos/mozilla-firefox/firefox/contents/toolkit/components/translations/bergamot-translator/bergamot-translator.js"
ENGINE_VERSION = "3.0"
# Files for every phone and every channel of Firefox, or for Android, which takes the smaller models.
FOR_ALL = {"", "env.appinfo.OS == 'Android'"}
# The shortlist ("lex") makes it faster, but breaks words.
KINDS = {"model", "vocab", "srcvocab", "trgvocab"}
OUT = os.path.join(os.path.dirname(__file__), "..", "..", "app", "src", "main", "assets", "translator")


def get(url):
    request = urllib.request.Request(url, headers={"User-Agent": "Tomesmith"})
    with urllib.request.urlopen(request, timeout=60) as answer:
        return answer.read()


def records(collection):
    return json.loads(get(SETTINGS + collection + "/records"))["data"]


def version(text):
    """Releases only: "2.1a1" is a test version."""
    return tuple(int(x) for x in text.split(".")) if text.replace(".", "").isdigit() else None


def file_of(record):
    attachment = record["attachment"]
    return {"address": ATTACHMENTS + attachment["location"], "size": attachment["size"], "sha256": attachment["hash"]}


def main():
    engine = [r for r in records("translations-wasm") if r["name"] == "bergamot-translator" and r["version"] == ENGINE_VERSION]
    if len(engine) != 1:
        raise SystemExit(f"The engine {ENGINE_VERSION} is not there once")
    models = [r for r in records("translations-models") if (r.get("filter_expression") or "").strip() in FOR_ALL and r["fileType"] in KINDS and version(r["version"])]
    newest = {}
    for r in models:
        pair = (r["fromLang"], r["toLang"])
        newest[pair] = max(newest.get(pair, (0,)), version(r["version"]))
    pairs = []
    for (source, target), best in sorted(newest.items()):
        files = {r["fileType"]: file_of(r) for r in models if (r["fromLang"], r["toLang"]) == (source, target) and version(r["version"]) == best}
        if "model" not in files or not ("vocab" in files or {"srcvocab", "trgvocab"} <= files.keys()):
            print("left out, incomplete:", source, target)
            continue
        pairs.append({"from": source, "to": target, "version": ".".join(map(str, best)), "files": files})
    catalog = {"engine": file_of(engine[0]), "pairs": pairs}
    os.makedirs(OUT, exist_ok=True)
    with open(os.path.join(OUT, "catalog.json"), "w", encoding="utf-8", newline="\n") as out:
        json.dump(catalog, out, indent=1, sort_keys=True)
        out.write("\n")
    script = base64.b64decode(json.loads(get(SCRIPT))["content"])
    with open(os.path.join(OUT, "bergamot-translator.js"), "wb") as out:
        out.write(script)
    print(len(pairs), "pairs, engine", ENGINE_VERSION, "script", hashlib.sha256(script).hexdigest()[:12])


main()
