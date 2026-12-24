"""Rebuilds shared/src/jvmShared/resources/translation/language_packs.json.

Source: the public Remote Settings collection that Firefox itself uses for on-device translation
(models are MPL-2.0, https://github.com/mozilla/translations). Only released versions are taken, the
newest per pair; the shortlist files are not needed by the Lirix engine. Run it to move to newer
models: every file stays pinned by size and SHA-256 of both the download and its unpacked content.
"""
import json
import pathlib
import re
import sys
import urllib.request

SERVER = "https://firefox.settings.services.mozilla.com/v1"
COLLECTION = SERVER + "/buckets/main/collections/translations-models-v2/records"
TARGET = pathlib.Path(__file__).resolve().parent.parent / "shared/src/jvmShared/resources/translation/language_packs.json"
# Some pairs are published twice; the smaller memory-optimised build marked for Android runs everywhere.
AUDIENCES = ("", None, "env.appinfo.OS == 'Android'")
KINDS = {"model": "model", "vocab": "vocab", "srcvocab": "source", "trgvocab": "target"}


def read(url):
    with urllib.request.urlopen(url, timeout=60) as response:
        return json.load(response)


def main():
    base = read(SERVER + "/")["capabilities"]["attachments"]["base_url"]
    versions = {}
    for record in read(COLLECTION)["data"]:
        if record["fileType"] not in KINDS or record.get("filter_expression") not in AUDIENCES or not re.fullmatch(r"\d+(\.\d+)*", record["version"]):
            continue
        pair = f"{record['sourceLanguage']}-{record['targetLanguage']}" if "en" in (record["sourceLanguage"], record["targetLanguage"]) else None
        if pair:
            versions.setdefault(pair, {}).setdefault(tuple(map(int, record["version"].split("."))), []).append(record)
    packs = {}
    for pair, found in sorted(versions.items()):
        version = max(found)
        records = found[version]
        kinds = sorted(KINDS[r["fileType"]] for r in records)
        if kinds not in (["model", "vocab"], ["model", "source", "target"]):
            sys.exit(f"{pair} {version}: unexpected files {kinds}")
        packs[pair] = {
            "version": ".".join(map(str, version)),
            "files": [{
                "name": KINDS[r["fileType"]], "path": r["attachment"]["location"],
                "bytes": r["attachment"]["size"], "sha256": r["attachment"]["hash"],
                "unpackedBytes": r["decompressedSize"], "unpackedSha256": r["decompressedHash"],
            } for r in sorted(records, key=lambda r: KINDS[r["fileType"]])],
        }
    TARGET.write_text(json.dumps({"base": base, "packs": packs}, indent=1) + "\n", encoding="utf-8", newline="\n")
    sizes = [sum(f["bytes"] for f in p["files"]) for p in packs.values()]
    print(len(packs), "packs,", min(sizes) // 10**6, "-", max(sizes) // 10**6, "MB")


if __name__ == "__main__":
    main()
