# Glacite Tunnels

**Files**: `lodestone/glacite/GlaciteTunnelsFeature.java`, `lodestone/glacite/GlaciteItems.java`,
`client/GlaciteTunnelsClient.java` -- plus shared `lodestone/sacks/SackMessages.java`
and `lodestone/sacks/PendingCraftOffsets.java`.

## What it does

Tracks profit from two independent sources while in Dwarven Mines/Mineshaft
(`HypixelLocation.isInGlaciteTunnels()`):

1. **Sacks** -- parses `[Sacks]` chat messages' hover text for added/removed item lines,
   same base pattern this repo's `mining/SackParser.java` already uses, but with two
   corrections Lodestone's version adds that this repo's parser doesn't do:
   - **Gemstone tier cascade**: 80 Rough gems auto-upgrade into 1 Flawed (then Flawed
     into Fine, Fine into Flawless, at the same 80:1 ratio) inside the sack itself, which
     shows up as a same-tick "-80 Rough / +1 Flawed"-shaped pair of sack lines. Handled
     by `SackMessages.nextGemTierFor()`.
   - **Supercraft offsetting**: crafting something *out of* a sack item (e.g. crafting a
     Flawless Jade out of sacked Fine Jades) fires the craft message and the sack-removal
     message as two separate, not-necessarily-adjacent chat lines. `PendingCraftOffsets`
     records the craft and nets it against the next matching sack removal so it isn't
     double-counted as a "sold" item.
2. **Corpse loot** -- parses the Glacite corpse loot-block chat message (title + bonus
   drop + item lines + closing "▬" bar), same shape as this repo's own
   `GlaciteCorpseTracker`-style messages elsewhere, but as its own parser here since the
   item set (`GlaciteItems.CORPSE_ONLY_ITEMS`) and pricing need to line up with this
   feature's own `PeriodTracker`.

Pricing: `BazaarPrices.instantBuy()` for sack/corpse revenue, `buyOrder()` for the
Umber/Tungsten key cost (tracked as a pseudo-item whose stored "count" *is* the coin
cost directly, subtracted from the total in `content()` rather than priced per-unit).

## What's deliberately cut (not silently missing)

- **Mineshaft Advisor** (recommending which Mineshaft type to dig based on expected
  value) -- a bigger, separate feature; not requested as part of this port.
- **Perfect-tier gemstone craft-up via Gemstone Crystal** -- the cascade above stops at
  Flawless; Perfect requires a different, rarer crafting path Lodestone's own tracker
  also doesn't fully cover yet.

## Worth double-checking before merge

- `GlaciteTunnelsClient.stripLeadingIcon()` strips a leading Private-Use-Area glyph
  (U+E000 to U+F8FF, Minecraft's custom item-icon glyph range) some corpse-loot item lines have before the item name. Ported
  from Lodestone's confirmed-working version; hasn't been re-verified against this
  repo's own chat rendering, so worth a real in-game corpse-open test.
- Like every chat-parsing feature in both projects: not yet confirmed against a real
  Glacite Tunnels play session in *this* codebase specifically (the parsing logic itself
  is proven in Lodestone, but the wiring here is new).
