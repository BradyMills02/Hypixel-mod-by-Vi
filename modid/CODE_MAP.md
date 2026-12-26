# Code map

Where to look. Paths are under `src/main/java/vi/modid/`. Open the files named for your job, not the whole tree.

## How a feature is wired
- Settings and on/off: `<area>/<Name>Feature.java`, registered in `core/Features.java`.
- Behaviour (events, panels): usually `client/<Name>Client.java`, started from `client/SkyHubClient.java`.
- Pure logic with no game classes sits next to the feature, so it can be tested with plain Java.

## Shared helpers
| Need | Look in |
|---|---|
| Chat, tab list, sidebar, island | `skyblock/ChatFeed, TabList, Sidebar, SkyBlockLocation, Text` |
| Item prices | `skyblock/ItemPricer, LowestBinPrices`, `mining/BazaarPrices` |
| Item gains, sacks | `skyblock/ItemFeed`, `items/SackLogFeature` |
| Panels and Edit HUD | `hud/Panel, HudManager, HudWidget` |
| Menus (look) | `client/gui/Ui, Rounded, SkyHubScreen` |
| Session, daily, total, AFK, saving | `tracker/`, `lodestone/PeriodTracker`, `core/SafeFiles` |
| Per profile files | `core/Profiles` |
| World drawing | `render/WorldRender` |
| Glow outlines | `mixin/MinecraftGlowMixin`, `EntityTeamColorMixin` |

## Areas
| Folder | What is in it |
|---|---|
| `mining/`, `crystalhollows/` | mining profit, glacite, forge timers; hollows map, routes, chests |
| `dungeons/`, `kuudra/` | map, splits, score, waypoints, chest value and profit; Kuudra run and profit |
| `diana/` | burrows, mobs, loot, past events |
| `slayer/`, `combat/` | slayer timer, loot, highlights, Sven T5; deployables, cooldowns, quiver |
| `fishing/`, `foraging/`, `hunting/`, `chocolate/` | those skills, shards and the planner |
| `farming/`, `greenhouse/`, `minions/` | pests and visitors; greenhouse planner; minion fuel and profit |
| `items/`, `itemsearch/`, `bazaar/` | price breakdown and tooltips; item search, shopping list; price alerts |
| `pets/`, `misc/`, `party/`, `rift/`, `cakes/`, `calendar/` | pet display and wheel; buffs and rare drops; party glow; rift and Split or Steal |
| `whatsnew/`, `compat/` | patch notes screen; other mod checks |

## Where to add notes after a change
`../gradle.properties` (version), `src/main/resources/assets/modbyvi/whats_new.json`, `TEST_CHECKLIST.md`, `README_SETUP.md`.
