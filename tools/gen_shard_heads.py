"""Builds assets/modbyvi/hunting/shard_heads.json (Bazaar id to head texture) from the MIT
NotEnoughUpdates item repo. Run from the repo root: python3 tools/gen_shard_heads.py"""
import concurrent.futures
import json
import re
import urllib.parse
import urllib.request

REPO = "https://raw.githubusercontent.com/NotEnoughUpdates/NotEnoughUpdates-REPO/master/"
OUT = "modid/src/main/resources/assets/modbyvi/hunting/shard_heads.json"


def fetch(path):
    with urllib.request.urlopen(REPO + urllib.parse.quote(path), timeout=60) as r:
        return json.load(r)


def texture(attribute):
    tag = fetch("items/" + attribute["internalName"] + ".json").get("nbttag", "")
    found = re.search(r'Value:"([A-Za-z0-9+/=]+)"', tag)
    return found.group(1) if found else None


attributes = fetch("constants/attribute_shards.json")["attributes"]
with concurrent.futures.ThreadPoolExecutor(12) as pool:
    textures = list(pool.map(texture, attributes))
heads = {a["bazaarName"] or "SHARD_" + a["displayName"].upper().replace(" ", "_"): t for a, t in zip(attributes, textures) if t}
with open(OUT, "w", encoding="utf-8") as f:
    json.dump(heads, f, separators=(",", ":"))
print(len(heads), "heads of", len(attributes))
