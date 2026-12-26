# Mod by Vi setup

1. Install JDK 25 and IntelliJ IDEA Community Edition.
2. This zip has no Gradle wrapper (I couldn't generate it offline). Easiest fix:
   - Go to https://fabricmc.net/develop/template, pick Minecraft 26.3, mod id `modid`,
     package `vi.modid`, Mojang mappings, and download it.
   - Copy `gradlew`, `gradlew.bat`, and the `gradle/` folder from it into this project.
   - (Or if you have Gradle installed: `gradle wrapper --gradle-version 9.5.1`)
3. Open this folder in IntelliJ (File > Open), let Gradle sync.
4. Build: `./gradlew build` (Windows: `gradlew.bat build`). Jar is in `build/libs/modbyvi-<version>.jar`
   (ignore the -sources jar).
5. Put the jar in your Modrinth instance's mods folder (instance > Folders > Mods).
6. In game press Right Shift to open the menu (rebindable in Controls).

**Mod id is now `modbyvi`** (it was the template's `modid`). When you update, delete the old `modid-*.jar` from the
mods folder, or both copies load. Your settings and trackers are kept (settings live in `config/skyhub*.json`, trackers in
`config/skyhub_profiles`). If you had
changed the menu key, set it again in Controls.

If the build fails, paste me the errors. The most likely spots are in
`SkyHubClient.java` (keybind API) and `SkyHubScreen.java` (rendering/mouse API).

---
# Separate stats for each SkyBlock profile (0.35.0)

Stats and trackers are kept per SkyBlock profile and change by themselves when you switch. The profile comes from Hypixel's
"Profile ID" chat line. Settings, panel positions, own prices, waypoints and routes are shared by all profiles.

- Files: `config/skyhub_profiles/<profile id>/`. `profiles.json` next to those folders lists which ID is which profile.
  Where a section below names a tracker file such as `config/skyhub_minions.json`, it is in that folder now.
- Files from before 0.35.0 went to the profile you played last. The originals are in `config/skyhub_profiles/before_profiles`.
- `/lodestone profile` says which profile is shown. `/lodestone profile claim` gives the old stats to the profile you are on
  now; what was already counted on it goes to the other profile in return.
- The Inferno Minion slots are set per profile too, since they describe the minions on it.

# Mining Profit Tracker (v0.2)

Enable it in the menu: Mining tab > Mining Profit Tracker (toggle on, click the card to open settings).
Drag the HUD around with the HUD X / HUD Y sliders. "Reset" starts a new session.

How it works
- Reads Hypixel's "[Sacks] +X items" chat messages (the hover text lists each item). Only items
  that go into sacks are counted. Items that land in your inventory are NOT counted yet.
- Items from the Bazaar (claimed, bought or refunded, read from the `[Bazaar]` chat lines) are left out for a minute after.
- Every item is converted to raw units, then re-packed into the most compact sack-safe form:
  the first enchanted tier (Enchanted Coal, etc.) for normal items, Flawless for gemstones
  (1 Flawless = 80 Fine = 6,400 Flawed = 512,000 Rough). Leftovers spill into lower tiers.
- Prices: Hypixel's public Bazaar API, refreshed every 2 minutes. Instant Sell or Sell Offer,
  minus your Bazaar tax (one setting for every tracker: Mod Settings > Bazaar Tax, default 1.25).
- Only counts on the mining islands: Gold Mine, Deep Caverns, Dwarven Mines, Crystal Hollows, Mineshafts. The timer stops elsewhere.
- Profit/hr only counts time while you're gaining items (see "Tracker panels" below).

Fixing data without recompiling
- config/skyhub_mining_items.json holds only your own changes; the built-in list is loaded first, so fixes to it
  reach you with each update. Add an item, or your own version of one, and restart the game:
  `[{"name": "Hard Stone", "id": "HARD_STONE", "enchanted": {"name": "Enchanted Hard Stone", "id": "ENCHANTED_HARD_STONE", "ratio": 576}}]`
  If a tier isn't on the Bazaar it is skipped automatically and the next tier down is used.

If nothing shows up when you mine
- Check that Sack Notifications is on in SkyBlock's settings, under Chat Feedback. The tracker reads those messages.
- Turn on "Log Sack Messages (debug)", mine a bit, then send me the "[Sacks] message" lines
  from logs/latest.log.

---

## New on this branch

- **Pet Wheel** (Items & Pets): press R for a wheel of pets for your island. Picking one sends `/pets` and lights the pet up; you click it. Optional "Equip From The Wheel" (off by default) passes your click to the pet instead. Saved in `config/skyhub_pet_wheel.json`.

- **Bazaar Price Alerts** (Items & Pets): "Add Alert", search an item, type your price. "My Alerts" lists them. Saved in `config/skyhub_bazaar_alerts.json`.
- **What's New popup**: shows on the title screen. "Skip" hides it for that update. Text is in `assets/modbyvi/whats_new.json`.
- **Crystal Path Lines**: locations from Waypointer's "[WP] Detected" lines, your own visits, then Skyblocker. Straight lines join the places in run order, starting at the nucleus: blue is walked, yellow starts with `/warp cn`. "Run Order" picks the shortest run or the closest place every time, and "Compare Both Orders In Chat" shows both. "Walking Line To Next Stop" is off by default. There is a "Warp now" hint, and a key (N) that sends `/warp cn` anywhere in the Hollows. Logs `[crystal route]` lines to `logs/latest.log`.
- **Mining route** (needs the walking line): the first trip towards each crystal in a lobby may dig a two high tunnel where that saves a lot of walking (pink parts). Turn it off with "Mining Route The First Time", or show it again with "Show Mining Routes Again".
- **Crystal Hollows Map** (Mining): places come from NPCs that talk to you, the sidebar, the Wishing Compass, coordinates players write in chat ("divan 690 100 280") and Skyblocker's own list if it is installed. For that, keep Skyblocker's Crystal Hollows waypoints and "Find in chat" on. The route uses the same list.
- **Wishing Compass Solver**: use the compass, walk 8 or more blocks to the side in the same area, use it again. Needs the Crystals part of the tab list to know which ones you have.
- **Metal Detector Helper**: walk past one Keeper, hold the detector and stand still for a second in one to three places. Chest list from SkyHanni's data (MIT, licence beside it).
- **Powder Chest Highlight & Timer / Loot Tracker**, **Nucleus Run Profit**: loot is read from the reward list in chat only. Own prices in `config/skyhub_chest_loot_prices.json` and `config/skyhub_nucleus_prices.json`.
- **Worm & Scatha Alert**, **Golden Goblin Highlight**, **Crystal Hollows Area Walls** (off by default).
- Each of these has a "Log ... (debug)" switch. If one does nothing, turn it on, try again and send `logs/latest.log`.
- **Jungle Crystal Cheese**: three waypoints from the right-hand door guardian. Stand outside the door and face it once. Each spot has a Calibrate button. To test without the key, type `/lodestone jungle` (or turn off "Need Key Hand-In First").

## Dev tab (debug settings)

Every "Log ... (debug)" switch and test tool is on the **Dev** tab at the bottom of the sidebar, grouped by the tab its
feature is on. Click a group to open it. Wherever these notes say to turn on a "Log ..." switch, look there.
The lines go to `logs/latest.log`.

"Show All Hidden Particles" (Dev > Mod Settings) brings back every particle this mod hides, straight away.

## What's new in this version

- **Mod Settings tab** (top of the sidebar, opens by default): "Edit HUD" opens a screen where you drag overlays
  to move them and scroll the mouse wheel over one to resize it. Also a global HUD size slider and a reset button.
  Any HUD element registered through `HudManager.register(new HudWidget(...))` shows up there automatically.
  The bar at the top of Edit HUD sorts panels by **where** they pop up (All, "Here" = the island you're on now,
  Hub, Mines, Galatea & Park, Crimson Isle, Garden, Private Island, Rift, Slayer areas, Anywhere) and **when**
  (Always, While fishing / mining / foraging / hunting, Diana event, Slayer quests, Pop-ups). Picking a place
  also shows "Anywhere" panels unless you turn "+ Anywhere panels" off. "Show list" lists the shown panels grouped
  by place; click a name to make its outline flash. Hover a panel to see its place and timing. Press H to hide the bar.
  New panels should tag themselves with `.where(HudWidget.Where.X).when(HudWidget.When.Y)` (default Anywhere / Always).
- **Mining Profit prices fixed/diagnosed**: prices now come from the top of the Bazaar order book (with a fallback),
  the HTTP status is checked, and the HUD shows the reason in red if prices can't load. Unpriced lines show `n/a`
  instead of `0`. There is a "Refresh Now" button in the tracker's settings, and a per-widget HUD size slider.
- **Jungle Crystal Cheese** (Mining tab): when the Jungle Key leaves your inventory in the Crystal Hollows, a
  waypoint is placed at (reference guardian + offset). It stays until you pick up the Amethyst crystal.
  The offset defaults (+61, -44, +18) are unverified community numbers - use **Calibrate** while standing on the
  real spot to save your own.
- **Crystal Path Lines** (Mining tab): draws lines between the crystal places known in this lobby, in the order
  to do them.

Debug: turn on "Extra Debug Logs" in Dev > Mod Settings, then check `logs/latest.log` for `[guardian chat]` /
`[crystal chat]` lines if a trigger doesn't fire.

---
# Diana Tracker (Events > Diana)

Turn it on in the menu: Events tab > Diana > Diana Tracker. Move/resize it with Mod Settings > Edit HUD.

Every Diana panel shows **Event** (the current mayor term), **Total** (all your events together, also the ones imported
from SBO) or **Session**. Open your inventory and click the grey word at the bottom of a panel to switch. Treasures are
only counted since 0.19.0 and Burrow Speed since 0.27.0, so their Total starts there.

What it tracks:
- **Time** actually spent doing Diana. It pauses after "Pause When Idle" minutes with no burrows or drops, and when you leave the Hub.
- **Burrows** dug, and burrows/hour.
- **Crown coins**: coins eaten by your Crown of Avarice while you're digging, read from the crown's own counter
  (`collected_coins` on the item). Each crown is tracked by its item UUID, so swapping crowns mid-session
  never counts as a fake jump; "[2 crowns]" shows when you used more than one. The "Crown" line shows the
  crown you're wearing, its total out of 1B, and how long until it maxes at your session rate.
- **Burrow coins**: "Wow! You dug out X coins!" coins that went to your purse (only when no Avarice crown is
  eating them, so nothing is counted twice).
- **Loot value**: RARE DROP messages plus [Sacks] gains while you're digging (a drop and its later sack
  message count once). Bazaar items are priced live. Items the Bazaar doesn't sell (Manti-core, Shimmering
  Wool...) use the cheapest Buy It Now price, before auction fees ("Use Auction Prices" turns that off). To set your
  own price, put it in `config/skyhub_diana_prices.json` (name -> coins each) and press "Refresh Now". Unpriced
  items show `n/a` and don't count toward profit; rare ones are listed first so they can't be missed.
- **Profit** = loot value + burrow coins + crown coins (turn off "Count Crown Coins as Profit" if you'd rather
  not count coins sitting in the helmet).

Panels (each has its own Show switch, and Edit HUD moves them):
- **Diana Loot**: drops, burrows, profit and profit per burrow. The percent next to a rare drop is how often its mob
  dropped it (Chimeras per Minos Inquisitor you dug out).
- **Diana Mobs**: mobs dug out, their share of all mobs and mobs per hour. "Mobs Order" sorts by rarity or by count.
- **Diana Treasures**: what treasure burrows gave you, read from "RARE DROP! You dug out a ..." and "Wow! You dug out X
  coins!". Coins are split by size ("One Line per Coin Size" off puts them on one line). They count here even when a
  Crown of Avarice takes them. Counted since 0.19.0, so its per hour numbers only use the time since then.
- **Diana Stats** and **Crown of Avarice**.
- "Dark Box Behind Diana Panels" turns the box behind all of them on or off.

Session totals reset with the Session > Reset button or when you restart the game. Mayor-term totals are saved in
`config/skyhub_diana.json` and keep going until the next mayor takes office; "Past Diana Events > Open"
lists every term, and a click on one shows its drops, mobs and treasures.

**Import from SBO** (in the Diana Tracker settings and on the Past Diana Events screen) reads the events SkyblockOverhaul
saved in `config/sbo/<your account>` on this computer. SBO's files are never changed.
- Both mods count the same digs, so nothing is added up: of each number the higher one is kept. You can import again any time.
- Also imported: Scavenger and Four-Eyed Fish coins, shards and loot shared drops, which Mod by Vi doesn't count itself, and
  the "mobs since" numbers when SBO saw at least as much of the latest event.
- SBO doesn't save which treasures a burrow gave, so Diana Treasures stays as it was. Session also stays.
- Your numbers from before the first import are kept in `config/skyhub_diana.before-sbo.json`. To go back, close the game and
  rename it to `skyhub_diana.json`.

If something isn't counted: turn on "Log Diana Chat / Crown Reads (debug)" and send me the `[diana chat]` /
`[diana crown]` lines from logs/latest.log.

## Burrow Finder (Events > Diana, on by default)

- **Mark Burrows Near You**: burrows within about 30 blocks, from their particles, while you hold your spade. Start is
  green, Mob red, Treasure gold.
- **Find Next Burrow From The Arrow**: reads the arrow above a burrow you dug. It points exactly at the next one.
- **Find Burrow From Your Spade (Echo)**: works out the end of the spade's trail from its first drips.
- A guess goes away or moves to the next block that fits once you are close, spade in hand, and see no burrow there
  for about 4 seconds in a row. Putting the spade away starts that wait over.
- **Tell Me When To Use My Spade**: when a chain is done with no burrow within 90 blocks, or when an arrow wasn't read.
- **Try Spots I've Found Burrows On First**: every block you see a burrow on is remembered in
  `config/skyhub_burrow_spots.json`. When an arrow fits several places, those are tried first.
- **Warps**: shows the Hub warp that gets you there soonest and the seconds it saves. It learns your travel speed, how long
  warps take and what you lose after landing from your last trips (`config/skyhub_burrow_travel.json`). The **Warp Key**
  has no key at first. One press sends one `/warp`. Turn off warps you haven't unlocked (Taylor and Dark Auction start off).
- Each burrow is a block of solid color that shows through walls. Colors are under **Colors**.
- **Only With A Griffin** (Events > Diana, on by default) hides the Diana panels, burrow markers, hints and mob glow while no Griffin is out: 60 seconds after you swap pets, and not while a mob you dug up is still near. Cocoon markers stay. Tracking goes on. The pet comes from the tab list ("Pet:"), chat and the Pets menu; while it is not known, everything shows.
- Guesses only show on grass, also with a plant, leaves or a fence on top. The mod remembers the ground of the Hub parts you passed since starting the game, so far guesses are checked too. In a part you have not been near yet, a guess can still look like it floats until you get closer.
- Markers only show in the Hub. Burrows are forgotten once you have been out of the Hub for 2 minutes, logging off included. Change it with **Forget Burrows After Leaving The Hub** (0 = at once). In the Hub they are kept for 30 minutes.

It reads what the server sends, so it also works with particles turned down in the video settings. If a guess is wrong or
missing: turn on Dev > Diana > "Log Burrow Finder (debug)" and send me the `[burrow finder]` lines from logs/latest.log.

## Burrow Speed (Events > Diana, on by default)

- **Last 10 min** and **Best 10 min**: burrows per hour over 10 minutes of digging. The best is kept until you reset it.
- **Traveling / Fighting / Searching / Digging**: share of your time and seconds per burrow. Fighting is from the mob coming
  out until that burrow is finished, Searching is while no burrow is marked, Digging is while you stand at one. The biggest
  is orange. Breaks longer than "Pause When Idle" aren't counted.
- Shows in the Hub for 5 minutes after your last dig. Click the grey word under it for Event, Total or Session.

## Diana Mob Highlight (Events > Diana, on by default)

Your own Diana mobs get a glowing outline around the model while they're in view (never through walls). The color shows
how often burrows give that mob, common to rare:

- White: Minos Hunter, Siamese Lynxes
- Green: Stranded Nymph, Cretan Bull
- Blue: Harpy, Gaia Construct
- Purple: Minotaur, Minos Champion
- Cyan (elusive): Sphinx, Minos Inquisitor, Manticore, King Minos

Only one Siamese Lynx of a pair can be hit at a time, and the game shows angry villager particles over it. Only that one
glows, and the glow moves when the particles do. Both glow until the particles have been seen, so if particles are
hidden by another mod or setting, both stay lit.

A mob is yours when the "Spawned by: <you>" line under its name has your name. With "Only Highlight My Mobs" off, other
players' mobs glow grey. If a mob is outlined wrongly or not at all: turn on "Log Mob / Spawned By Lines (debug)" and send me the
`[diana highlight]` lines from logs/latest.log.

## Cocooned Mob Marker (Events > Diana, on by default)

When chat says "CAUGHT! You cocooned a ..." for a Diana mob, the spot gets a box, a beam and a label with the mob's
name, distance and a rough hatch countdown (about 6.4 s). After it hatches the marker moves to where you last had the mob
in sight; it never shows a mob's position through walls. It goes away when the mob dies near you, when you come back and
the mob isn't there, after "Remove Marker After" minutes, or when you change lobby.

If a marker is in the wrong place or goes away too early: turn on "Log Cocoon Markers (debug)" and send me the
`[cocoon marker]` lines from logs/latest.log.

---
# Hunting tab + Chocolate Shop Shards

**Your shard counts.** Open `/huntingbox` (and page through it) or `/am` once. The mod reads each shard's level,
progress and un-syphoned count from the tooltips and saves them to `config/skyhub_shards.json`. Re-open it after
hunting or buying to refresh. Fix one by hand with `/vishards set <count> <shard name>`; check one with
`/vishards <shard name>`.

**Hunting > Shard Planner** (click Open):
- *Max Next*: every attribute you haven't maxed, cheapest first. "By: Coins" uses Bazaar prices (Instant Buy or
  Buy Order); "By: Hunting Time" uses hunting rates. Each shard uses whichever is cheapest: buying/hunting it, or
  fusing it. "Sort: Next Level" ranks by the cost of just the next level. "Started Only" hides attributes at 0.
- *Fusion Only*: shards you can't hunt, with their cheapest fusion.
- Click any row to see the full fusion tree and a shopping list. Type to search (name, attribute, family, skill).
- Shard tooltips anywhere (Bazaar, Hunting Box, /am, your inventory, chests) show how many you have, how many
  more you need to max, shards to syphon for the next level, any you're carrying, and the Bazaar cost to max
  (toggle in the settings).
- Syphoning keeps the counts right: syphoning in /huntingbox is re-read from the menu, syphoning from /am takes
  the same amount off your un-syphoned count, and right-clicking shard items (one or a whole stack) adds them to
  your Hunting Box count. Dropping shards or moving them into chests doesn't count.

Data: shards, fusion recipes and default hunting rates come from SkyShards (github.com/Campionnn/skyshards,
MIT licence - see assets/modbyvi/hunting/SKYSHARDS_LICENSE.txt). A copy ships in the jar and a fresh one downloads
from GitHub once a day into `config/skyhub_hunting/`. The default rates assume max gear; put your own in
`config/skyhub_hunting/my_rates.json` ("Grove": 120 = 120 shards/hour) and press Reload.

**Hunting > Hunting Tracker**: shards caught this session, shards/hour and coins/hour, as a HUD panel (move it in
Mod Settings > Edit HUD). It counts chat messages that name a shard, and adds them to your saved counts.

**Events > Chocolate Factory > Chocolate Shop Shards** (on by default): hover a rabbit shard in the Chocolate Shop to
see Have / Missing, "Buy now" (missing, capped by what's left of the yearly limit) and chocolate to finish.
Purchases from chat are counted straight away. `/vishards` lists all four.

**Not confirmed in-game yet**: Hypixel's exact wording in the Hunting Box / Attribute Menu tooltips, the shop
tooltip, and shard chat messages. If something is off, turn on the debug toggle for that feature and send me the
`[shard menu]`, `[shard syphon]`, `[shard chat]` or `[chocolate shop]` lines from logs/latest.log.

**Bazaar fix**: Hypixel's `buy_summary` is the sell offers and `sell_summary` the buy orders (the names are back to
front). BazaarPrices had them swapped, so Mining Profit and Diana loot were valued at the instant-BUY price. They now
use the real instant-sell price, so those numbers will read a bit lower (and correct).

---
# Fishing Tracker, Foraging Tracker, Rare Drop Animation

Turn them on in the menu: **Fishing > Fishing Tracker**, **Foraging > Foraging Tracker**, **Items & Pets > Rare Drop
Animation**. Move/resize the panels with Mod Settings > Edit HUD.

**Tracker panels** (Mining, Glacite, Hunting, Slayer, Diana, Fishing, Foraging, Inferno Minions). The grey word under a
panel says what it shows: **Session**, **Daily** (starts again at midnight) or **Total**. The Diana
panels show **Event** (the mayor term), **Total** or **Session** instead. Open your inventory (or any chest/menu) and click the word to switch. On Session there is also a red **Reset
Session** line: click it, then click **Confirm Reset** within 4 seconds. Daily and Total are kept. **Pause When Idle
(min)** in each tracker's settings stops the timer when nothing new has arrived for that long (0 = never, and Inferno
Minions starts at 0). On the Fishing Profit panel, click the **type** tag (e.g. "Auto: Water") to switch fishing type:
Auto > Water > Lava > Treasure > Trophy Fish > Trophy Frogs.

**Fishing Tracker** keeps a separate pile for every *area + fishing type* (e.g. "Crimson Isle | Trophy Fish",
"Galatea | Water"), each for the session and for all time (`config/skyhub_fishing.json`).
- Area = the island from the tab list's "Area:" line. Galatea shows as "Galatea" (its tab name is now Moonglade Marsh).
- Type on Auto: Water or Lava from where your bobber is; **Trophy Fish** when lava fishing on the Crimson Isle with
  Trophy Hunter/Ember armor or after a trophy fish in the last 10 min; **Trophy Frogs** on the Lotus Atoll after a
  trophy frog in the last 10 min. **Treasure** has no reliable signal, so pick it yourself (click the tag).
- **Fishing Profit panel**: items you gain while fishing ([Sacks] messages + items that land in your inventory),
  treasure coins, profit and profit/hr, casts, time. Bazaar price, or NPC price for things not on the Bazaar
  (setting). Your own prices: `config/skyhub_fishing_prices.json`.
- **Sea Creatures & Bait panel**: every sea creature, its share of your catches and per hour, creature-per-cast %,
  double hooks; bait used per type, per hour, bait per creature and bait cost/hr; trophies by tier; treasure by
  GOOD/GREAT/OUTSTANDING.
- **Fishing Stats screen** (Fishing Tracker > Open): the same for any area/type or all of them, session or all-time,
  with "1 per N casts" for each creature and the full loot list.
- Bait: read from the bait in your last hotbar slot ("Bait Remaining: N") or bait stacks; a drop right after a cast
  counts as used.
- Sea creature list: from SkyHanni-REPO (MIT, see `assets/modbyvi/fishing/SKYHANNI_REPO_LICENSE.txt`); refreshed from
  GitHub once a day into `config/skyhub_fishing/`.

**Foraging Tracker**: separate piles for **Galatea**, **Torrhus Canyon** and **The Park** (toggle each), session and
all time (`config/skyhub_foraging.json`). Counts logs and drops (sacks + inventory) while you're chopping (axe in hand),
Tree Gifts (trees helped, whole trees), Forest/Desert Whispers, HOTF XP, Tree Gift bonus drops and tree mobs, profit/hr.
"All-Time Per Island > Print to Chat" lists each island. Your own prices: `config/skyhub_foraging_prices.json`.

**Mining Profit** now ignores sack items while the Fishing or Foraging tracker is active, so loot isn't counted twice.

**Rare Drop Animation**: the Totem of Undying pop-up, showing the item you got. It waits ~1.5s for the real item to
land in your inventory (so heads and glint look right); if it went to your sacks it builds the item from Hypixel's
item list instead. Filters: drop message level (RARE / VERY RARE / CRAZY RARE / INSANE), minimum item rarity
(default Epic; items whose rarity is unknown, like enchanted books, always pass), pet drops, fishing treasure,
trophy fish/frog tier, Tree Gift bonus drops. Optional totem sound. "Test With Held Item" plays it with what you hold.

**Not confirmed in-game yet**: the Trophy Frog chat wording (I match "TROPHY FROG! You caught ... TIER"), the
exact Tree Gift hover text, and the inventory-click buttons. Debug toggles: "Log Fishing Chat / Bait / Items",
"Log Tree Gift Chat", "Log Drops", and Dev > Mod Settings > "Extra Debug Logs" for `[item feed]` lines.

# Hook & Bobber Timer (Fishing > Hook & Bobber Timer)

A small HUD panel that shows while your bobber is out:
- **Bobber**: seconds since you cast. Turns red after a time you choose (default 30s), so you notice a forgotten cast.
- **Fish**: Hypixel's own countdown that floats above the bobber ("1.5s"), then **!!! Reel in** in green when a fish
  bites. Optional sound on "!!!" (volume setting).

Display and sound only: it never reels in or recasts for you. Move/resize it with Mod Settings > Edit HUD.

**Not confirmed in-game yet**: the exact countdown text above the bobber. If the Fish line stays on "waiting", turn on
"Log Names Above The Bobber (debug)", cast a few times, and send the `[hook timer]` lines from `logs/latest.log`.

# Party Glow (Social > Party > Party Glow)

Players in your party get a coloured glowing outline (the same outline as vanilla's Glowing effect).

- **Who counts as party:** if the **Hypixel Mod API** mod is installed (it is in Skyblock Enhanced), the list
  comes straight from Hypixel and is exact. On top of that, party chat lines are read: `/party list`,
  "X joined the party", "You'll be partying with", leaves, kicks, disbands, Party Finder joins and party chat.
  Without the Mod API, type `/party list` once after joining a party.
- A party member only glows while you can actually see them. There is no through-walls option on purpose:
  Hypixel's rules ban mods that let you see past blocks.
- Settings: Glow Colour, Max Distance, chat notes when the list changes, "Re-read Party Now", "Forget Party List".
- Debug: "Log Party Messages (debug)" writes every party chat line and Mod API answer to `logs/latest.log`
  (lines start with `[PartyGlow]`).

# Minion Fuel Tracker (Private Island > Minion Fuel Tracker)

Open each minion's menu once on your island (right-click it like normal). The mod reads the fuel slot and remembers
that minion by its spot, then a HUD panel counts every minion's fuel down in real time, soonest to run out first.
Fuel keeps burning while you're offline, so the countdown does too.
- **Stacked fuel**: put as many fuels in as you like (e.g. 5 Inferno fuels). The total time for the whole stack is
  shown. Legendary Inferno fuel doesn't stack in your inventory, so the minion's slot only shows "1": add the fuel
  while the menu is open and every fuel that leaves your inventory adds 24h. If a minion still has fuel in its slot,
  it is never shown as out.
- Where the time comes from: Hypixel's remaining-time line on the fuel if it has one; otherwise stack size x how long
  one fuel lasts (Inferno fuels 24h each, Enchanted Coal 24h, Enchanted Charcoal 36h, Hamster Wheel 24h...). Times
  that are worked out or only shown in whole days get a `~`.
- Minions with permanent fuel (Plasma Bucket, Everburning Flame, Solar Panel...) are hidden, since they never run
  out. Turn on "List Minions With Permanent Fuel" to show them with `∞`.
- The panel only shows on your Private Island (setting "Only Show Panel On Private Island").
- Chat message and sound when a minion runs out, wherever you are (also for minions that ran out while you were away).
- Hover the fuel in a minion's menu to see when it runs out, as a day and time.
- Settings: hide minions with no fuel, only show minions running low (and the "low" hours), most rows, coordinates,
  fuel name, "Forget All Fuel Data" (use it after you move minions around; profit history is kept).

Display only: it reads the menu you opened and never clicks or moves anything.

**Not confirmed in-game yet**: Hypixel's exact remaining-time wording on the fuel, and that fuel sits in slot 19. If a
minion shows "no fuel" when it has some, turn on "Log Minion Menu Fuel Slot (debug)", open that minion, and send the
`[minion fuel]` lines from `logs/latest.log`. Data file: `config/skyhub_minions.json`.

# Minion Profit Tracker (Private Island > Minion Profit Tracker)

Every time you open a minion, whatever is new in its storage since your last look counts as made by that minion.
The first time you open a minion it just remembers what's there; profit starts from the next visit.
- The main panel only shows while a minion's menu is open (drawn on top of the menu). Turn off
  "Only Show While A Minion Menu Is Open" to keep it up all the time.
- In a minion's menu the panel lists only that minion (coins, rate, every drop). Turn off
  "In A Minion Menu, Show Only That Minion" to list every minion there instead.
- **Inferno** minions get their own "Minion Profit (Inferno)" panel that stays up all the time (move it in Edit HUD).
  Turn off "Inferno Minions On Their Own Panel" to put them back in the main panel.
- Main panel is grouped by skill: Farming, Mining, Combat, Foraging, Fishing.
  Each group has its own total, its minions and its own drops. Turn off "Group By Skill" for one list.
- Panel: each minion's coins made so far and coins per day (or per hour), best first, total per day in the header,
  and a **Drops** list: every item made, how many, coins, and the drop rate per day (or hour). Turn on
  "List Drops Under Each Minion" to see each minion's own drops and rates. Rates show after an hour of watching.
- Prices: Bazaar instant sell (or sell offer, or NPC sell), minus Bazaar tax, NPC price for items not on the Bazaar.
  Your own prices go in `config/skyhub_minion_prices.json` (item name -> coins each, or "npc").
- Only storage going UP counts. Collecting, or a hopper selling items, never adds profit. Items you collect into
  your sacks were already counted while they sat in the minion, so sack messages aren't counted again.
- Not counted: items in storage chests placed next to the minion, and items a hopper sold between your visits.
- By default the panel only shows on your Private Island. "Profit History > Reset" starts over.

**Not confirmed in-game yet**: which slots of the minion menu are storage (rows 2-5, columns 4-8). If counts look wrong,
turn on "Log Minion Storage Reads (debug)", open the minion, and send the `[minion profit]` lines.

---
# Rift tab: Ubik's Cube Timer

Rift tab > Ubik's Cube Timer (toggle on, click the card for settings).

- When a Split or Steal match ends Hypixel says "You earned X Motes in this match!". That starts a 2-hour timer
  (change it with "Cooldown (minutes)"). The timer is saved in `config/skyhub_rift.json`, so it keeps counting while
  the game is closed.
- A HUD panel shows "Ready in 1h 23m 05s" or "READY". Move/resize it in Mod Settings > Edit HUD. "Show Panel" can
  hide it outside the Rift.
- When it runs out you get a chat line and a sound. "Hold Reminder Until I'm In The Rift" waits until you enter the
  Rift; "Remind Again Every" repeats it until you play again.
- Buttons: "I Just Used It" starts the timer by hand (if the message wasn't caught), "Mark Cube As Ready" clears it.
- If the timer doesn't start on its own: turn on "Log Rift Chat Lines (debug)", play a match, and send the
  `[ubik cube]` lines from `logs/latest.log`.

## Split or Steal Rounds (Rift tab)

- Counts the rounds of each Split or Steal game from Hypixel's "ROUND 7 (FINAL): You chose ..." lines and keeps your
  average. The panel shows on top of the menu while you play; a chat line only you see sums up each game.
- The NPC's name changes, so it's recognised by what it does: a game counts when your opponent split in every round,
  worked out from the Motes you got. "Count Games With: Anyone" counts every game. All games are saved in
  `config/skyhub_split_or_steal.json`, so changing this applies to old games too (games from before 0.33.0 all count).
- A game you leave early isn't counted.
- If a game is counted wrong: turn on "Log Split or Steal Rounds (debug)" (Dev tab), play a game, and send the
  `[split or steal]` lines from `logs/latest.log`.
---
# Century Cake Reminder (Items & Pets > Century Cake Reminder)

- Reads "Yum! You gain +1 Magic Find for 48 hours!" and "Big Yum! You refresh ..." and starts a 48-hour timer per cake.
  Saved per SkyBlock profile in `config/skyhub_cakes.json`, so it keeps counting while the game is closed.
- Reminds you before they run out (30 minutes, can be changed) and when they have. Cakes eaten together give one reminder.
  "Remind Again Every" repeats it until you eat them. In Dungeons and Kuudra it waits until you leave.
- The panel shows how many are active and when the next one runs out: in the last 3 hours, always, or never.
- A cake you have not eaten again for 7 days is forgotten. "Forget This Profile's Cakes" clears them all.
- Cakes are remembered while the feature is off too. Debug: `[century cakes]` lines ("Log Century Cakes" on the Dev tab).
---
# New in this batch (settings search, alerts, slayer timer, calendar, chat cleanup, waypoints, prices)

- **Search bar** (top-right of the menu): click it or just start typing. Shows matching features from every tab,
  with the tab name in blue, and opens the settings that match. Esc clears the search; Esc again closes the menu.
- **On-Screen Alerts** (Mod Settings): shared position, size, how long alerts stay and their sound volume.
  "Show" tries one. The alert also appears in Edit HUD as "On-Screen Alerts".
- **Sea Creature Alert** (Fishing): big alert + sound for rare sea creatures (or Legendary+/Epic+/every creature), a chat
  line with how many sea creatures it took this game session, and an optional Double Hook alert. Debug: `[sea creature alert]`.
- **Bait Warning** (Fishing): while your bobber has been out in the last 30 s, counts bait in your inventory
  (stacks, or "Bait Remaining: N" in the lore). Alerts once at "low" (slider) and once at "none". Small "Bait" panel too.
- **Slayer Boss Timer** (Combat > Slayers): spawn-to-kill time, best per boss (saved in `config/skyhub_slayer.json`),
  session average, kills and bosses/hour, failed quests, and a "boss spawned" alert. Reads "SLAYER QUEST STARTED!",
  "NICE! SLAYER BOSS SLAIN!" / "SLAYER QUEST COMPLETE!", "SLAYER QUEST FAILED!" and the sidebar's "Slayer Quest" /
  "Slay the boss!" lines. Debug: `[slayer timer]` logs both.
- **Slayer Boss Highlight** (Combat > Slayers): outlines slayer bosses of every type. "Only Highlight My Bosses"
  (on by default) only boxes bosses with your own "Spawned by: <you>" line under them; turn it off to also box other
  players' bosses in grey. The Tier V Sven is left to the Sven T5 Helper when that is on. Debug: `[slayer highlight]`
  logs each boss and the "Spawned by" lines next to it.
- **Ability Cooldowns** (Combat): a timer for each item ability you use, with a panel (Edit HUD: "Ability Cooldowns"),
  an alert + ding when it is ready again (only for cooldowns of at least N seconds, default 3), and dungeon class
  abilities' "... is now available!" passed on as an alert. Cooldowns come from your hotbar items' lore
  ("Ability: X RIGHT CLICK" / "Cooldown: 10s"). A use is seen from the action bar ("-70 Mana (Instant Heal)") or a
  right-click; "This ability is on cooldown for 3s." corrects the timer. Hints (dropdown "Best Time To Use Hints"):
  low health with a heal ability ready, and abilities with a long cooldown (default 20s+) ready when your slayer boss
  spawns. "Countdown On Hotbar Slots" (on by default) draws the seconds left right on the hotbar slot of each item
  whose ability is cooling down, with the slot darkened by how much is left ("Darken Hotbar Slot While On Cooldown"),
  so it follows your items when you swap and works on every island. Display only, it never uses an ability for you. Debug: `[ability cd]` logs hotbar abilities, action bar
  and chat lines.
- **SkyBlock Calendar** (Events > Calendar): SkyBlock date/time and countdowns to Jacob's Contest (:15 every hour),
  Dark Auction (:55), Cult of the Fallen Star, Spooky Festival, Season of Jerry, New Year, Traveling Zoo, Hoppity's
  Hunt, new mayor and bank interest. Pick events in "Which Events To Show"; optional chat reminder N minutes before.
  Only shows while you're on SkyBlock.
- **Chat Cleanup** (Social > Chat): switches to hide ability damage, ability cooldown, "blocks in the way", mana,
  kill combo, Watchdog, friend/guild join, lobby join and profile lines. Your own phrases go in
  `config/skyhub_chat_filters.txt` (one per line), then press Reload. [Sacks] lines are never hidden. Debug: `[chat cleanup]`.
- **Custom Waypoints** (Social > Waypoints): `/viwp add <name>`, `/viwp addat <x> <y> <z> <name>`, `/viwp list`,
  `/viwp remove <name or number>`, `/viwp clear`. Saved per island in `config/skyhub_waypoints.json`.
  Ones saved while the mod could not tell the island ("Unknown" in the file) show on every island.
  Coordinates posted in party chat ("x: 12, y: 70, z: -5" or "12 70 -5") make a temporary orange waypoint that
  disappears after a few minutes or when you reach it. Debug: `[waypoints]`.
- **Item Price Tooltip** (Items & Pets): Bazaar instant-buy / instant-sell and NPC sell price on SkyBlock items,
  plus the whole-stack value.
  **Price Breakdown**: hover an upgraded item (or enchanted book) in any inventory and a panel appears beside the
  inventory (left by default, or right; it shrinks to fit). Not in the tooltip. It lists: base item (lowest BIN / Bazaar), each enchant book with the XP levels it takes to apply, Hot / Fuming Potato Books,
  Recombobulator, Art of War / Peace, Wood Singularity, Farming for Dummies, Jalapeno, Polarvoid, Mana Disintegrator,
  Transmission Tuners, Etherwarp Merger, ability scrolls, and the total. Then the total XP levels, the XP points that
  takes (cheapest way: gain each enchant's levels from 0, apply, repeat) and how many Grand / Titanic / Colossal
  Experience Bottles buy it (cheapest by default, or pick one). Stars, reforges and gemstones aren't priced yet.
  "?" means no price / no known XP cost. Collection XP discounts (-25% on some enchants) aren't applied.
  XP costs come from NEU-REPO's enchants_xp_cost (MIT, `assets/modbyvi/data/`). Debug toggle logs the hovered
  item's hidden data as `[price breakdown]`.
- **Commissions & Powder** (Mining): your commissions (DONE in green) and powder from the tab list, with powder gained
  this session and powder/hour (pauses when powder stops going up; spending powder never counts as negative).
  Needs the Commissions / Powders widgets on in Hypixel's /tab settings. Debug: `[mining info]`.
- **Active Pet Display** (Items & Pets): your pet and its XP line from the tab list's "Pet:" widget, plus a level-up alert.
  Debug: `[pet display]`.
- **Pest Alert** (Farming): big alert + sound with the plot number when pests spawn. Debug: `[pest alert]`.
- **Pest Loadout Swap** (Farming): popup + sound telling you when to swap for pest farming. Just before the pest
  cooldown ends: swap to your pest chance pet (Mosquito) and Pesthunter equipment. When pests spawn: swap to your
  killing pet (Hedgehog) and Blossom. When they're all dead: swap back to your farming pet. Pick your pets and the
  warning time in its settings; a small Pests panel (Edit HUD) shows the cooldown, pests alive and which loadout you
  should be in. Reads the tab list "Pests" widget (turn it on with /widgets if the panel shows "?"); without it, it
  times from the last spawn using "Your Pest Cooldown". Debug: `[pest swap]`.
- **Trophy Fish Checklist** (Fishing): Bronze / Silver / Gold / Diamond counts for all 18 trophy fish, from the Fishing
  Tracker's all-time numbers (catches before Mod by Vi tracked them aren't known). Shows on the Crimson Isle while the
  fishing panels are up.
- **Hoppity Egg Alert** (Events > Chocolate Factory): alert when a Hoppity's Hunt egg appears. Debug: `[hoppity egg]`.
- **Edit HUD snapping**: dragged panels snap to screen edges, the centre and other panels' edges (blue guide line).
- **Peek mode** (Mod Settings): the tracker panels only show while an inventory is open.
- **Show Panel** (in each tracker's settings): off hides that panel but the tracker keeps counting. Fishing and Diana have
  one switch per panel. Edit HUD still shows hidden panels so you can move them.

# Beacon Reminder (Foraging > Beacon Reminder)

- Popup + sound when a foraging beacon (Moonglade Beacon) stack wears off on Galatea. Tuning the beacon gives everyone
  on the island +1 stack for 20 minutes, and each stack runs out on its own timer.
- **Remind Me When**: "Every Stack Lost" (default) or "All Stacks Gone" (only when the last one runs out).
- **Early Warning**: a heads-up this many seconds before a stack runs out (0 turns it off). It only knows the timing of
  stacks it saw get added, so stacks that were already there when you joined show "?" until they're gone.
- **Also Tell Me When I Can Tune It Again**: popup when the widget's Cooldown says AVAILABLE.
- A small Beacon panel (Edit HUD) shows stacks, when the next one wears off, and the tune cooldown.
- Reads the tab list beacon widget, so turn it on with /widgets if nothing shows. It never alerts when you change
  servers, leave Galatea or hide the widget. Debug: `[beacon]` (turn on "Log Beacon Tab Lines" and send the
  `[beacon]` lines from logs/latest.log so the wording can be confirmed).

# Mining Routes and Foraging Routes (Mining > Mining Routes, Foraging > Foraging Routes)

Follow a route: a line through numbered points, with the next point boxed in white and a short line from you to
it. When you get within the "reached" distance (3 blocks by default) the next point moves on, and the route loops
back to point 1 at the end. Nothing is drawn through blocks.

**Import a route you found online**
1. Copy the route text (select it, Ctrl+C). Route posts are usually a long `[{"x":...` block.
2. In game press Right Shift, open Mining (or Foraging), click the route feature to turn it on, then press **Import**.
   Or type `/viroute mining import <name>` / `/viroute foraging import <name>`.
3. Import while you are on the route's island; the route only shows on the island it was imported on
   (`/viroute <kind> here` moves it to the island you are on).

Formats read: ColeWeight / SkyHanni JSON (the usual one), Skytils exports (`<Skytils-Waypoint-Data>...`),
Skyblocker exports (`[Skyblocker-Waypoint-Data-V1]...`), any JSON with x/y/z per point, and plain text with one
`x y z` per line. An export with several groups becomes several routes.

**Commands** (`/viroute mining ...` or `/viroute foraging ...`): `import [name]`, `list`, `use <name>`, `off`,
`delete <name>`, `export` (copies the route as ColeWeight JSON to share), `new [name]` then `add` at each spot
(`undo` removes the last), `skip`, `back`, `restart`, `here`.

Saved in `config/skyhub_routes_mining.json` and `config/skyhub_routes_foraging.json`.
Debug: "Log Route Imports (debug)" writes `[routes] import ...` lines to `logs/latest.log` if a route won't import.

# Dungeons tab (Run, Party, Boss, Loot)

All dungeon features are off until you click them on (Right Shift > Dungeons). They only read Hypixel's chat, tab
list, sidebar and menus, and only draw panels, tooltips and alerts. Nothing clicks, leaps, chats or solves for you.

**Confident (built from wording that has been stable for years)**
- **Run Splits & Stats** (Run): live run clock and splits: Blood Open, Blood Clear, Portal, Boss (F7/M7: Maxor,
  Storm, Terminals, Goldor, Necron, Wither King). Green = at or under your best for that floor. Per floor it keeps
  runs, average time, best run and S+/S count, and writes a summary in chat at the end. Saved in
  `config/skyhub_dungeons.json`.
- **Run Info Panel** (Run): secrets found vs needed for the floor, crypts x/5, deaths, puzzles, cleared %, party
  classes, blessings and an **estimated** score (beta) with an alert at 300. Turn on "Paul's EZPZ Perk" when Paul's
  perk is active. Speed score is assumed max, so very slow runs read a little high.
- **Dungeon Alerts** (Run): key picked up (and by whom), blood door opened, Watcher done spawning, blood cleared,
  teammate died, and a crypt reminder at the boss (or after N minutes) when you have fewer than 5 crypts.
- **Death Tracker** (Run): panel listing who died this run, how many times, and what killed them last (most deaths
  first), plus a death summary in chat when the run ends.
- **Death-Save Timers** (Run): countdown for Bonzo's Mask (fragged ⚚ too), Spirit Mask and Phoenix pet after they
  save you, with an alert when each is ready. Cooldowns can be changed in the settings.

**Beta (needs a real run to confirm Hypixel's wording)**
- **Party Finder Helper** (Party): "Missing: Healer, Tank" and whether your class is free on each group in the Party
  Finder menu; a chat line with everyone's class when someone joins; alerts for your class taken, a class level
  below your minimum, or a player on your avoid list. Avoid list: `/viavoid add <name> [note]`,
  `/viavoid remove <name>`, `/viavoid list` (saved in `config/skyhub_pf_avoid.txt`).
- **Spirit Leap Helper** (Party): class and DEAD on each head in the Spirit Leap / Infinileap menu, plus a party list
  sorted by class next to the menu.
- **F7 / M7 Terminals** (Boss): progress of each Goldor section, time per section, and terminals per teammate.
- **Reward Chest Value** (Loot): in Wood to Bedrock reward chests (also from Croesus): each item's price, total, cost
  and profit. Bazaar first, then auction lowest BIN (from moulberry.codes, refreshed every 5 minutes).
- **Dungeon Profit** (Loot): runs, chests opened, loot, chest and Kismet Feather cost, profit per hour and per floor.
  A chest counts when the "CHEST REWARDS" chat line appears. Saved in `config/skyhub_dungeon_profit.json`; turn on
  "Log Dungeon Profit" if a chest is not counted.

**Dungeon Waypoints (beta, Map)**

Imports the text Odin's `/dwp export` makes (Base64 or plain JSON): copy it, then press Import or use `/vidwp import`.
Importing again replaces the list, and the old one is kept as `config/skyhub_dungeon_waypoints.previous.json`. Unlike
Odin, walls hide the waypoints, and links are not loaded. Rooms are recognised with Odin's room list (BSD 3-Clause, see
`assets/modbyvi/dungeons/ODIN_LICENSE.txt`). With the Dungeon Debug Log on, `[dungeon] room` lines say which room it
found and `[dungeon] unknown room` lines which ones it doesn't know. A waypoint marked as a secret hides for the rest of
the run when you click its chest, lever or skull, its chest is open, its item is picked up near you or a bat dies there;
`[dungeon] secret` lines say which one and why. Lists imported before 0.32.0 must be imported again for this.

**Dungeon Map (beta, Map)**
- Redraws the rooms from the dungeon map item in hotbar slot 9 (nothing else: no block or mob scanning, no secrets).
  Room colours: brown normal, green entrance, red blood, purple puzzle, orange trap, yellow miniboss, pink fairy,
  grey not opened yet. A white tick = cleared, green tick = all secrets, red cross = failed puzzle.
- **Class splits:** each room gets an outline in the colour of the player who should clear it (Archer red, Berserk
  orange, Mage aqua, Healer pink, Tank green) and their first two letters (or class letter). Clearers (Archer,
  Berserk, Mage) each get one side of the map with about the same number of rooms; Healer and Tank get the puzzles
  (or set "Puzzles Go To" to Everyone); the Mage is marked on Blood. Sides follow where each player already is, and
  a room stays with whoever had it, so colours don't jump as more of the map opens. Dead players get no new rooms.
- **S+ planner:** "S+: clear N more of T" uses the same score estimate as Run Info (speed assumed max, secrets assumed
  to reach the floor's needed % unless you turn that off). Before every room is visible the total is an estimate from
  the tab list. Once every room is visible, rooms you can leave are striped grey (dead ends far from the entrance
  first, never puzzles or blood) and nobody is given them.
- **Secrets per room:** once you stand in a room, it shows secrets found/total (e.g. 3/7, green when all found),
  read from Hypixel's "3/7 Secrets" on the action bar. Rooms you never walk into show no number. Each room
  keeps the last count you saw in it.
- Debug: with "Dungeon Debug Log" on, `[dungeon] map ...` lines list the grid, every room and its owner, and
  `[dungeon] map secrets` lines show the action bar text each count came from.

**If something doesn't trigger:** turn on Dev > Dungeons > "Dungeon Debug Log" (and "Log Reward Chest Items" for chest
value), play a run, then send the `[dungeon]` lines from `logs/latest.log`.

## Working alongside other SkyBlock mods

Every Mod by Vi chat reader now listens through one early hook (`skyblock/ChatFeed`). It sees each chat and action-bar
line before other mods' chat filters (and our own Chat Cleanup) can hide it, and it never hides anything itself. So a
hidden `[Sacks]`, `RARE DROP!` or "on cooldown" line is still counted.

**Other Mods Check** (Mod Settings): "Check now" lists the other SkyBlock mods you have loaded and the settings in each
that change lines we read or show the same thing twice. It never edits their configs.

## Features filled in from other mods

All display and alerts only. Each has a debug toggle that logs the lines it reads (wording is from memory until
confirmed in `logs/latest.log`).
- **Slayer Loot Tracker** (Combat > Slayers): drops from `RARE DROP!` style lines while a slayer quest is on the
  sidebar or for 30 s after the boss dies, Bazaar value, bosses/hour, coins/hour. Prices in
  `config/skyhub_slayer_prices.json`. Only chat drop lines count, so armour swaps and storage moves can't add loot.
  The timer behind the hourly numbers pauses when there is no kill, drop or boss fight for "Pause When Idle" minutes.
- **Garden Visitors** (Farming): who is waiting (tab list "Visitors: (N)"), next visitor timer, alerts on a new visitor
  and a full queue.
- **Crop Fever Timer** (Farming): alert and countdown when you catch Crop Fever, count per session.
- **Glacite Cold & Mineshafts** (Mining): Cold from the sidebar with a warning before -100, mineshaft found alert.
- **Sack Pickup Log** (Items & Pets): short fading list of what went into your sacks, from the `[Sacks]` hover text.
  Lets you hide the sack spam and still see pickups.
- **Quiver Warning** (Combat): alert when the quiver is low or empty.

## Item Search and Shopping List

- Item Search: press **O** (rebindable) or type `/lodestone search`. It only knows what it has seen, so open your
  ender chest, backpacks, sacks, wardrobe, accessory bag, vault and island chests once. Tabs on the left pick All,
  Storage, Sacks or Island Chests. Sort by amount, price or rarity; **$** shows the total value (no auction prices).
  Click an item to light up every place it is in, shift-click to add it to the shopping list, right-click to pick one
  place or forget a place. It never opens anything for you. Right-click the search box to clear it. Vanilla also puts
  the Friends List on O; on SkyBlock, Item Search takes the key. Layout adapted from SkyOcean (MIT), see
  `assets/modbyvi/itemsearch/SKYOCEAN_LICENSE.txt`.
- Shopping List: shift-click an item in Item Search, or use **Add Items** in the Shopping List settings. It shows left
  of any open inventory or chest. Shift with + or - changes by 64. Clicking a Bazaar item's name runs `/bz`.
- Sack counts follow the `[Sacks]` chat messages (and "Moved ... from your Sacks"), so keep Sack Notifications on
  in SkyBlock's settings, under Chat Feedback. A sack marked "partial" is only known from messages: open it once.
  Debug: turn on "Log Sack Updates (debug)" and send the `[item search]` lines from `logs/latest.log`.
- Each profile has its own remembered items (told apart by Hypixel's "Profile ID:" line). The Shopping List is shared.
- Saved in `config/skyhub_item_index.json` and `config/skyhub_shopping_list.json`.
- Menu titles are not confirmed in game yet. If a place never shows up, send the menu's title.

**Kuudra** (Dungeons & Kuudra): Run and Profit panels. Chat lines, the salvage formula, key costs and chest slots
come from IQ Addons (github.com/pehenrii/IQ), Apache License 2.0, see `assets/modbyvi/kuudra/IQ_ADDONS_LICENSE.txt`.
Key costs are estimates. Not yet tested in real runs: turn on both Kuudra debug toggles for your first run.


# Deployable Alerts (Combat > Deployable Alerts)

A small panel with the time left on your own power orb, flare, lantern, umberella, black hole or totem, with alerts
for running out soon, ran out and out of range (each can be turned off). Move it in Edit HUD.
It picks up a deployable when you use the item and it appears next to you; a totem is found by its Owner line.
Not yet tested on Hypixel: turn on "Log Deployable Lines (debug)" or Test Mode and search the log for [deployable].
Flares with a deployable skin are not recognised.

## Cookie & God Potion Timers and Pet XP Per Hour

- Cookie & God Potion Timers (Items & Pets, off by default): time left on both, per SkyBlock profile, with a warning when low and when gone. Move it in Edit HUD. Saved in `config/skyhub_buffs.json`. Debug tag `[buffs]`.
- Pet XP Per Hour (Active Pet Display setting, off by default): a line on the pet panel with XP per hour and time to level 100 or 200. Needs the tab list Pet widget (`/widget`).

## Forge Timers

- Forge Timers (Mining, off by default): what is in each forge slot and the time left, per SkyBlock profile, with an alert when something is ready. Open The Forge once to read it. The tab list Forges widget also updates it. Move it in Edit HUD. Saved in `config/skyhub_forge.json`. Debug tag `[forge]`.

# Greenhouse Planner and Greenhouse Panel (Farming > Greenhouse, 0.36.0)

Open it from Farming > Greenhouse Planner or with `/lodestone greenhouse`. Display only: it never plants, waters or clicks.

- **Planner**: pick a plant on the left, click slots to place it, right-click takes it away, dragging paints. For a mutation,
  *Free Spot* keeps a spot open for it to grow in (yellow = the recipe is right, red = something is missing) and *Plant* places
  the mutation itself. A green dot is an empty slot where something could grow. North is up; *Turn* turns the whole layout.
  *Copy* and *Paste* share a layout as text.
- **My Slots**: click the slots you haven't unlocked. *All Slots* ignores that for one layout (second and third greenhouse).
- **What To Grow**: an estimate of coins a day. It counts the spots that fit, the chance to appear, growth time, how often you
  harvest and your Farming Fortune (both in the settings), and the time to regrow mutations that get used up. It does not count
  rare drops, armor crops, the Harvest Bounty or the mutation item itself.
- "Analyzed" is ticked by you: Hypixel's menu for it isn't read yet.
- **Plan in the greenhouse**: found by the Carpenter NPC. If it doesn't show, stand in the greenhouse and type
  `/lodestone greenhouse here`.
- **Greenhouse Panel**: right-click a plant with the Plant Diagnostics Tool to add it. The length of a growth cycle is learned from
  two checks in different cycles; until then only the next growth is known.
- Debug: `[greenhouse]`. Saved per profile in `skyhub_greenhouse.json`.
- Plant data and pictures come from SkyShards (greenhouse.skyshards.com, MIT), see
  `assets/modbyvi/greenhouse/SKYSHARDS_LICENSE.txt`. The suggested layouts are made by this mod.
- Not confirmed in game yet: how plant heads are named, what a locked slot looks like, Timestalk's drops and the Godseed rule.

## Changes in 0.37.1
- Diana Tracker: rare drops and sack items only count if Diana can drop them. Anything you dig out always counts.
- Hunting Tracker: only catch messages count. Moving or fusing shards does not.
- Frozen Corpse drops that are not on the Bazaar count at lowest BIN.
- Kuudra Profit: "Kuudra Pet Extra Crimson Essence (%)", 0 to 20.
- Slayer Boss Highlight and Sven T5 Helper only draw what you can see, never through walls.

## Kuudra pet (0.38.0)
- Open the Pets menu page that has your Kuudra pet. The bonus is saved per profile and only goes up.
- To use your own number, or after selling the pet, turn off "Read Kuudra Pet From The Pets Menu" and use the slider.
