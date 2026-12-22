# Shard Planner plan (branch shard-planner)

Full-screen planner that ranks attribute shards by what to get first. Not built yet.

## Already there
- ShardData: 325 shards with rarity, skill, Bazaar id and fusion recipes. No effect text or per-level values.
- Progress stores: AttributeShardProgress (exact level, from the Attribute Menu and siphon chat) and
  ShardOwnership (syphoned and Hunting Box count). Keep both files, add a read-only combined view.
- ShardRarity level costs, FusionSolver, BazaarPrices, TextBox, rounded drawing from WhatsNewScreen.

## Missing data
- Effect text and numbers. NotEnoughUpdates data repo (MIT, licence already shipped) has level I text for its
  326 attributes. Generate shard_effects.json from it, and also save effect lines during the menu scan.
- Assumed: value at level N is level I value times N (unverified, label "est.").

## Ranking
- Best first: stat gained by the next level / coins for the shards still needed. Ready-to-syphon first.
- Coins: cheapest of Bazaar or fusion. No price goes last, never free.
- Only compare within one goal (no exchange rate between, say, Farming Fortune and Strength).
- Damage: estimated percent from the player's Strength and Crit Damage.
- Cannot compute true DPS or profit per hour: show those as text, unranked.

## Screen
- Left rail of goals: All, Damage, Mana, Health/Defense, Magic Find, Farming, Mining, Foraging, Fishing,
  Hunting, Dungeons/Slayer, Misc. Sub-chips inside.
- Search, sort (Best first, Biggest increase, Cheapest, Closest to max), Next level / To max,
  Buy order / Instant buy, Hide maxed.
- Rows: rank, name, effect, level bar, gain, cost, source. Click for details and the fusion tree.
- Existing dark colours, rounded cards, no gradients.

## Unknown entries
Bundled id, then effect-text rules, then in-game category line, else Misc. Keep raw text and a "New" tag.

## Fix first
- Scanner treats a missing "to max" line as maxed; only accept that at level 10.
- Final max-level siphon message is probably missed; add debug logging.
- Siphon chat does not lower the box count. Scanner writes the file once per item, write once per scan.

## Build (parallel)
A data and classifier, B progress view and scanner fixes, C ranking (plain Java, testable), D screen.
Then wire up, retire the old screen, bump version, patch notes, in-game test.
