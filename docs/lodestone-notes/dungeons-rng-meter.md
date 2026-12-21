# Dungeons RNG Meter

**Files**: `lodestone/dungeons/DungeonsRngMeterFeature.java`,
`DungeonsRngMeterState.java`, `client/DungeonsRngMeterClient.java`.

## What it does

Estimates each Catacombs floor's RNG Meter % toward its selected drop, and shows a
deselect-threshold color warning on the HUD. Hypixel never exposes this percentage (or
the stored/required score behind it) in any chat line, so the estimate is built from two
real signals only:

1. **A real menu read**, anchoring the floor: opening the actual in-game RNG Meter menu
   (title `Catacombs (M3) RNG Meter`) gets scanned slot-by-slot for its tooltip text --
   `Progress: NN.N%` and a `stored/required` line -- which anchors that floor's % and
   score-per-percent going forward. Scanned up to 6 times over the first ~60 ticks after
   the screen opens, since the real menu's content can render in after the screen itself
   constructs.
2. **Every S/S+ run's own weighted score since that anchor** -- parsed from the
   `Team Score: N (Grade)` chat line, weighted S+ = 1.0, S = 0.7, everything else = 0.0
   (only S/S+ runs actually fill the meter). `Progress: ...%` plus the score accumulated
   since the anchor projects an estimated current %.

Also watches for the selection message (`You set your (...) RNG Meter to drop (...)!`)
to reset a floor's tracked state the moment a new item is selected, and the floor-header
chat line to know which floor a following score line belongs to.

## What's deliberately cut

- **Daemon Shard "Pity" multiplier** -- the original scales each run's score slightly
  faster based on the player's tracked Pity shard level. This repo's shard-tracking data
  model (`hunting.ShardOwnership`) is different enough from Lodestone's that wiring this
  in needs its own look rather than being guessed at here. Every run is scored at its
  raw, un-boosted amount for now.
- **Reward-chest drop detection** -- the original resets a floor's meter to 0 the moment
  it spots the target item in a Wood->Bedrock/Croesus chest (with a tie-break for floors
  sharing an identical target item), instead of waiting for the next manual menu open.
  Not ported; this port only re-anchors on a real menu read.
- **Tab-list bare stored/required secondary anchor** and **unclaimed-chest chat
  reminder** -- both smaller, separate features layered on top of the core estimate in
  the original; not part of this scope.

## Worth double-checking before merge

- Menu-scan regexes (`Catacombs \(([A-Z]\d+)\) RNG Meter`, `Progress: ([\d.]+)%`, the
  abbreviated-number `stored/required` pattern) are ported verbatim from Lodestone's
  confirmed-working scanner; worth one real in-game menu open to confirm this repo's own
  tooltip-reading path (`ItemStack.getTooltipLines`) renders the same lines Lodestone's
  version saw.
- Selection/floor-header/score chat regexes were re-verified word-for-word against
  Lodestone's actual `DungeonsRngMeterTracker.java` while writing this note -- they match
  exactly, so this one's lower-risk than it might look at a glance.
