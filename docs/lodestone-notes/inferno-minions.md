# Inferno Minions

**Files**: `lodestone/inferno/InfernoMinionsFeature.java`, `InfernoMath.java`,
`InfernoMinionGroup.java`, `InfernoFuel.java`, `Slot2Upgrade.java`,
`client/InfernoMinionsClient.java`.

## What it does

8 configurable minion slots (count, tier I-XI, fuel None/Rare/Epic/Legendary, Mithril
Infusion, Slot 2 upgrade, Super Compactor 3000, self-craft fuel, Capsaicin Eyedrops),
each with its own 24h fuel countdown (stacks on refuel, doesn't reset). Two separate
numbers, shown side by side:

- **Projected** -- `InfernoMath.build()` recomputes a full profit/day estimate from the
  configured slots every frame: revenue from every drop type the tier/fuel/upgrades
  imply, cost from fuel + setup, at live Bazaar prices.
- **Confirmed** -- a `PeriodTracker` (Session/Daily/Total) of real Chili Pepper drops,
  parsed from `[Sacks]` chat messages the same way Glacite Tunnels does, with the same
  Supercraft-offset correction.

Pricing deliberately mirrors Lodestone's own non-obvious choice here: revenue at
`instantBuy()` (what buying costs = what you'd get selling), cost at `buyOrder()` -- the
same "sell-offer for revenue, buy-order for cost" split Lodestone uses everywhere for
Inferno specifically (different from this repo's other trackers, which mostly use one
price mode throughout).

**Very Crude Gabagool is *not* pooled/netted.** Earlier Lodestone builds netted
self-produced Very Crude against self-fuel consumption and only priced the leftover.
That was explicitly reverted on the Lodestone side after the user who maintains it found
it misleading ("it actually just removes the amount... instead of giving gabagool a
price" -- a flattened net missed the point of self-fuelling). This port uses the current,
corrected math: production and consumption are two full, separately-priced numbers.
`vcSpare` (made minus needed) is shown as an informational line only and never affects
either price.

## What's deliberately cut

Only Chili Pepper is tracked on the confirmed side. The original Lodestone source tracks
five more rare drops (Inferno Vertex, Inferno Apex, Reaper Pepper, Gabagool the Fish,
Hypergolic Ionized Ceramics) via a GUI inventory-diff gated on clicking "Collect All" in
the minion's own menu -- that needs a hovered-slot mixin accessor this repo doesn't have.
The **projected** math still accounts for all six drop types regardless; only the
confirmed/actual tracker is narrower for now.

## The `/lodestone inferno fuel` command

`InfernoMinionsClient` registers its own, separate `/lodestone inferno fuel <slot>
<rare|epic|legendary> [days]` command tree (slot 1-8, days optional, default 1) that sets
a slot's fuel Setting and stacks `days * 24h` onto its countdown -- same stacking logic
as the GUI's own "Refuel +24h" button (`InfernoMinionsFeature.commandFuel()`).

This is **not** leftover duplicate functionality from the original Lodestone mod sitting
unused -- it's a deliberate compatibility shim. The collaborator on this port has that
exact command keybound via a macro/keybind that fires the literal chat text, and asked
for it to keep working after switching to this repo rather than being replaced outright
by the GUI-only config screen. Both paths (`/lodestone inferno fuel ...` and the GUI's
per-slot Settings) write to the same underlying `InfernoMinionGroup` objects, so there's
nothing to keep in sync between them.

## Worth double-checking before merge

- `InfernoMath`'s constants (tier seconds, fuel multipliers, buff bonuses, drop rates)
  are ported from Lodestone's current source, cross-checked there against an external
  reference Electron app -- not independently re-verified in this repo.
- Not yet confirmed against a real Inferno Minion build in *this* codebase (same caveat
  as the original Lodestone feature carried until it was played with for real).
