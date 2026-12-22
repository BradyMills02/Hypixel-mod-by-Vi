# Lodestone-ported features -- notes for reviewers

Three features ported from [Lodestone Profit Tracker](https://github.com/) into this
repo's own `Feature`/`Setting`/`Category` architecture, by request of this repo's
maintainer's collaborator. Each file below covers one feature: what it does, what it
deliberately does **not** do yet (and why), and anything worth double-checking before
merge. These are written so this project's own Claude (or any human reviewer) can see
the reasoning behind the code, not just the diff.

Scope, as requested: port Glacite Tunnels, Inferno Minions, and the Dungeons RNG Meter
from Lodestone "exactly like it is" there. Crystal Hollows/Sludge and Crimson Isle
trackers were explicitly excluded -- not an oversight.

- [glacite-tunnels.md](glacite-tunnels.md)
- [inferno-minions.md](inferno-minions.md)
- [dungeons-rng-meter.md](dungeons-rng-meter.md)

## Shared infra added (not duplicating anything that already existed here)

- `lodestone/PeriodTracker.java` -- one generic Session/Daily/Total tracker (idle
  auto-pause, daily rollover, JSON persistence) used by all three features instead of
  three separate per-area classes.
- `lodestone/HypixelLocation.java` -- a second location source, used
  only by these three features. This repo's existing `skyblock/SkyBlockLocation.java`
  (tab-list/sidebar reading) was deliberately **not** reused -- Lodestone's own project
  history confirmed via a real debug capture that this exact kind of tab-list reading
  carries zero location info on at least one real Hypixel setup, so these
  features get their location from Hypixel itself: the Hypixel Mod API's location packet when
  that mod is installed, otherwise one `/locraw` per server switch (never on a timer). Doesn't touch
  or regress any existing feature that already relies on `SkyBlockLocation`.
- `lodestone/sacks/SackMessages.java` + `PendingCraftOffsets.java` -- cross-message sack
  corrections (gemstone tier cascade, Supercraft offsetting) that this repo's own
  `mining/SackParser.java` doesn't handle (it only handles same-message compaction).
  Reused everywhere else as-is: `mining/BazaarPrices.java`, `skyblock/Text.java`,
  `hud/HudWidget.java`/`HudManager.java`, the whole `core/` Feature system.

## One thing worth flagging explicitly

`InfernoMinionsClient` registers a **second, separate command tree** under
`/lodestone inferno fuel <slot> <rare|epic|legendary> [days]`, alongside this repo's own
`/skyhub` config screen. This is intentional, not leftover/duplicate command noise: the
Lodestone side of this collaboration has that exact command keybound (via a macro/keybind
that fires literal chat text), and the ask was for it to keep working after switching
over, not to be redesigned. See `inferno-minions.md` for the detail.
