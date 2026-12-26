#!/usr/bin/env python3
"""Builds modid/src/main/resources/assets/modbyvi/hunting/shard_effects.json.

Source: github.com/NotEnoughUpdates/NotEnoughUpdates-REPO (MIT licence, shipped as NEU_REPO_LICENSE.txt beside the
output): constants/attribute_shards.json and items/<internalName>.json (level I lore).

Run from the repo root:  python3 -I tools/gen_shard_effects.py [--neu DIR] [--list]
--neu takes a local checkout of the repo instead of downloading. --list prints every tab for review.
"""
import concurrent.futures
import json
import os
import re
import sys
import urllib.parse
import urllib.request

RAW = "https://raw.githubusercontent.com/NotEnoughUpdates/NotEnoughUpdates-REPO/master/"
OUT = "modid/src/main/resources/assets/modbyvi/hunting/shard_effects.json"
NEU = sys.argv[sys.argv.index("--neu") + 1] if "--neu" in sys.argv else None
GOALS = ["DAMAGE", "DEFENSE", "MANA", "MAGIC_FIND", "FARMING", "MINING", "FORAGING", "FISHING", "HUNTING",
         "DUNGEONS", "MISC"]


def fetch(path):
    if NEU:
        with open(os.path.join(NEU, path), encoding="utf-8") as f:
            return json.load(f)
    req = urllib.request.Request(RAW + urllib.parse.quote(path), headers={"User-Agent": "shard-effects-generator"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.load(r)


def clean(s):
    s = re.sub("\u00a7.", "", s)
    s = re.sub(r"[^\x20-\x7e]", "", s)
    return re.sub(r" {2,}", " ", s).strip()


def level_one_text(item, ability):
    lore = [clean(x) for x in item["lore"]]
    start = next((i + 1 for i, x in enumerate(lore) if x.startswith(ability)), 0)
    end = next((i for i, x in enumerate(lore) if i >= start and re.search(r"You can S[yi]phon|Right-click", x)),
               len(lore))
    return " ".join(x for x in lore[start:end] if x)


# Flat stats the game names, and the tab each belongs to.
STATS = {
    "Health": "DEFENSE", "Defense": "DEFENSE", "True Defense": "DEFENSE", "Health Regen": "DEFENSE",
    "Vitality": "DEFENSE",
    "Strength": "DAMAGE", "Crit Damage": "DAMAGE", "Attack Speed": "DAMAGE",
    "Intelligence": "MANA",
    "Magic Find": "MAGIC_FIND",
    "Farming Fortune": "FARMING", "Farming Wisdom": "FARMING", "Overbloom": "FARMING",
    "Bonus Pest Chance": "FARMING", "Crop Growth": "FARMING",
    "Mining Speed": "MINING", "Mining Fortune": "MINING", "Mining Spread": "MINING", "Mining Wisdom": "MINING",
    "Gemstone Spread": "MINING", "Gemstone Fortune": "MINING", "Ore Fortune": "MINING", "Block Fortune": "MINING",
    "Cold Resistance": "MINING", "Heat Resistance": "MINING",
    "Fig Fortune": "FORAGING", "Mangrove Fortune": "FORAGING", "Helix Fortune": "FORAGING",
    "Foraging Fortune": "FORAGING", "Foraging Wisdom": "FORAGING", "Sweep": "FORAGING", "Timber": "FORAGING",
    "Fishing Speed": "FISHING", "Fishing Wisdom": "FISHING", "Sea Creature Chance": "FISHING",
    "Double Hook Chance": "FISHING", "Trophy Chance": "FISHING", "Treasure Chance": "FISHING",
    "Pressure Resistance": "FISHING", "Respiration": "FISHING",
    "Hunting Fortune": "HUNTING", "Hunting Wisdom": "HUNTING", "Tracking": "HUNTING",
    "Charm Chance": "HUNTING",
    "Combat Wisdom": "MISC", "Taming Wisdom": "MISC", "Enchanting Wisdom": "MISC", "Social Wisdom": "MISC",
    "Speed": "MISC", "Pet Growth": "MISC", "Coin": "MISC", "Tuning Points": "MISC",
}
STAT_RE = "|".join(sorted(map(re.escape, STATS), key=len, reverse=True))

# Where a thing that is not a flat stat belongs. First match wins; matched against "ability: text".
RULES = [
    (r"Damage against|more Damage|% more Damage|Damage dealt|damage from ranged|damage to Skeletal|"
     r"next hit deals|Damage per|melee damage|fire damage", "DAMAGE"),
    (r"Defense against|Defense is increased|max health|negate knockback|fall damage", "DEFENSE"),
    (r"\bMana\b|mana costs", "MANA"),
    (r"Dungeon|Catacombs|Kuudra|Slayer|(Ice|Spider|Crimson|Undead|Dragon|Wither) Essence|Superior Dragon",
     "DUNGEONS"),
    (r"RNG Meter|finding Dyes|drop their soul|Superpairs", "MAGIC_FIND"),
    (r"Hunting Axes", "HUNTING"),
    (r"Garden|Visitor|Pest|Crop|Mutations|Greenhouse|Warty|Composter", "FARMING"),
    (r"Lasso|Black Holes|by Traps|Fusion|Fusing|Safari|Salts|Lily Pads", "HUNTING"),
    (r"Mining|Pristine|Powder|Heart of the Mountain|HOTM|Pickaxe|Goblin|Crystal (Hollows|Nucleus)|Mineshaft|"
     r"Fossil|Gemstone|Ender Nodes|Scrap", "MINING"),
    (r"Fish|fish|bait|Bait|Chum|Sea Creature|Sea Lumies|[Cc]atches|Trophy|Flexbones|Bottles", "FISHING"),
    (r"\bTree|Chop an extra|Axe\b|Honey|Starlyn|Whispers|Forest Essence|Heart of the Forest|Sweep|Galatea", "FORAGING"),
]


def condition(text):
    """(words, weight) for effects that only work some of the time. The weight scales the gain when ranking."""
    checks = [
        (r"(?:against|on) ((?:Animal|Aquatic|Arthropod|Undead|Ender|Infernal|Woodland|Mythological|Frozen|"
         r"Skeletal|Subterranean|Arcane|Airborne|Critter|Magmatic|Construct|Cubic|Elusive|Humanoid|Pest) mobs)",
         0.1, "vs %s"),
        (r"damage to (Skeletal mobs)", 0.1, "vs %s"),
        (r"against (bosses and mini-bosses)", 0.5, "vs %s"),
        (r"towards (COMMON|UNCOMMON|RARE|EPIC) Attributes", 0.4, "%s attributes only"),
        (r"Tracking (?:towards|on) ([A-Z][\w ]+?)\.", 0.3, "%s only"),
        (r"(during the (?:night|day))", 0.5, "%s"),
        (r"(Mining Fiesta|Year of the Witch|Hoppity's Hunt|Winter Gift)", 0.25, "%s only"),
        (r"(when at full health)", 0.7, "%s"),
        (r"(under 20% maximum HP)", 0.2, "%s"),
        (r"(Grandma Wolf)", 10, "per %s combo"),
        (r"(for every digit)", 6, "per collection digit"),
        (r"(for each unique Common Attribute)", 40, "per common attribute"),
        (r"for every \+29 (Cold Resistance)", 3, "per 29 %s"),
        (r"(Frog|Spider) Pet", 0.3, "%s pet only"),
        (r"(Dragon Shortbow)", 0.2, "%s only"),
        (r"(melee) damage", 0.8, "%s"),
        (r"(fire) damage", 0.01, "%s damage only"),
        (r"from (ranged) weapons", 0.6, "%s"),
        (r"(When hit)", 0.5, "after being hit"),
        (r"while (?:on|in) (?:the )?([A-Z][\w' ]+?)(?:\.| if|$)", 0.4, "in %s"),
        (r"towards (Fig|Mangrove|Helix) Trees", 0.4, "%s trees"),
        (r"(on Pests|while any Weather|Plot currently has a)", 0.4, "sometimes"),
    ]
    for pattern, weight, words in checks:
        m = re.search(pattern, text)
        if m:
            return (words % m.group(1) if "%s" in words else words), weight
    return "", 1.0


def number(s):
    return float(s.replace(",", "").rstrip("."))


def effects(ability, text):
    cond, weight = condition(text)
    out = []

    def add(stat, value, unit, goal):
        # Intelligence also raises ability (magic) damage, so it belongs to Damage as well as Mana
        goals = ["DAMAGE", "MANA"] if stat == "Intelligence" else [goal]
        out.append({"stat": stat, "value": value, "unit": unit, "condition": cond, "factor": weight, "goals": goals})

    # "Your Strength is increased by +0.1%": a percentage of the stat itself
    m = re.search(r"Your (Strength|Crit Damage|Intelligence|Defense) is increased by \+([\d.]+)%", text)
    if m:
        add(m.group(1), number(m.group(2)), "%", STATS[m.group(1)])
        return out

    # Lifeline gives two things at once
    m = re.search(r"your Damage and Defense increase by \+([\d.]+)%", text)
    if m:
        add("Damage", number(m.group(1)), "%", "DAMAGE")
        add("Defense", number(m.group(1)), "%", "DEFENSE")
        return out

    # "+5 Mining Speed", "+10 Fig Fortune and +10 Mangrove Fortune", "+1 Mining Fortune, Farming Fortune, and ..."
    body = re.sub(r"for every \+29 Cold Resistance", "for every 29 cold", text)
    for m in re.finditer(r"\+([\d,.]+)(%%?) ((?:(?:%s)\b(?:, (?:and )?| and )?)+)" % STAT_RE, body):
        for stat in re.findall(STAT_RE, m.group(3)):
            add(stat, number(m.group(1)), "%" if m.group(2) else "flat", STATS[stat])
    if out:
        return out

    label = ability + ": " + text
    goal = next((g for pattern, g in RULES if re.search(pattern, label)), "MISC")
    m = re.search(r"(?:\+|by )([\d,.]*\d)(%?)", text)
    value, unit = (number(m.group(1)), "%" if m.group(2) else "flat") if m else (0.0, "flat")
    if goal == "DAMAGE":
        stat = "Damage"
    elif "Defense against" in text:
        stat = "Defense"
    elif "Mana regeneration" in text:
        stat = "Mana Regen"
    elif "Mana every time" in text:
        stat = "Mana per hit"
    else:
        stat = ""
    add(stat, value, unit, goal)
    return out


# "Your X Attributes are stronger": which attributes are in family X
FAMILIES = {
    "Resistance": lambda n, t, f: n.endswith("Resistance") and "against" in t,
    "Ruler": lambda n, t, f: n.endswith("Ruler"),
    "Atomized": lambda n, t, f: n.startswith("Atomized"),
    "Essence": lambda n, t, f: n.startswith("Essence"),
    "Hunter": lambda n, t, f: n.startswith("Hunter's"),
    "Echo": lambda n, t, f: n.startswith("Echo of"),
    "Wisdom": lambda n, t, f: n.endswith("Wisdom") and not n.startswith("Echo"),
    "Visitor": lambda n, t, f: n.startswith("Visitor"),
    "Tracker": lambda n, t, f: n.endswith("Tracker") or n == "Tracking",
    "Box": lambda n, t, f: n.endswith("Box"),
    "Sharpening": lambda n, t, f: n.endswith("Sharpening") and not n.startswith("Echo"),
    "Bucket": lambda n, t, f: n.startswith("Bucket"),
    "Unlimited": lambda n, t, f: n.startswith("Unlimited"),
    "Elemental": lambda n, t, f: "Elemental" in f,
}


def echo_family(text):
    m = (re.search(r'Your "?(\w+?)"? Attributes are \+([\d.]+)% stronger', text)
         or re.search(r"other shards in the (\w+) Family by \+([\d.]+)%", text))
    return (m.group(1), number(m.group(2))) if m else None


def main():
    constants = fetch("constants/attribute_shards.json")
    attrs = constants["attributes"]
    unconsumable = set(constants.get("unconsumable_attributes", []))
    with concurrent.futures.ThreadPoolExecutor(12) as pool:
        items = list(pool.map(lambda a: fetch("items/" + a["internalName"] + ".json"), attrs))

    out = []
    for a, item in zip(attrs, items):
        out.append({"id": a["shardId"], "name": a["abilityName"], "shard": a["displayName"],
                    "bazaarId": a["bazaarName"] or "SHARD_" + a["displayName"].upper().replace(" ", "_"), "rarity": a["rarity"], "family": a.get("family", []),
                    "consumable": a["bazaarName"] not in unconsumable,
                    "text": level_one_text(item, a["abilityName"])})
    for o in out:
        echo = echo_family(o["text"])
        if echo:
            family, value = echo
            members = [x for x in out if x is not o and FAMILIES[family](x["name"], x["text"], x["family"])]
            o["echo"] = {"family": family, "value": value, "members": [x["id"] for x in members]}
            o["effects"] = []
        else:
            o["effects"] = effects(o["name"], o["text"])
            o["goals"] = sorted({g for e in o["effects"] for g in e["goals"]}, key=GOALS.index)
    # An echo sits in every tab its family does; the second pass resolves echoes of echoes.
    by_id = {o["id"]: o for o in out}
    for _ in range(2):
        for o in out:
            if "echo" in o:
                goals = {g for i in o["echo"]["members"] for g in by_id[i].get("goals", [])}
                o["goals"] = sorted(goals, key=GOALS.index)
    for o in out:
        o["goals"] = o["goals"] or ["MISC"]

    with open(OUT, "w", encoding="utf-8") as f:
        f.write("[\n" + ",\n".join(json.dumps(o, separators=(",", ":")) for o in out) + "\n]\n")
    print("wrote", len(out), "attributes;",
          sum(1 for o in out if any(e["value"] for e in o["effects"])), "with a number,",
          sum(1 for o in out if "echo" in o), "echoes,",
          sum(1 for o in out if o["goals"] == ["MISC"]), "only MISC")
    if "--list" in sys.argv:
        for goal in GOALS:
            members = [o for o in out if goal in o["goals"]]
            print("\n== %s (%d)" % (goal, len(members)))
            for o in members:
                es = "; ".join("%s %g %s x%g %s" % (e["stat"], e["value"], e["unit"], e["factor"], e["condition"])
                               for e in o["effects"] if goal in e["goals"])
                print(o["id"], o["name"], "|", es or "echo %s %d" % (o["echo"]["family"], len(o["echo"]["members"])),
                      "|", o["text"][:60])


if __name__ == "__main__":
    main()
