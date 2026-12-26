# Mod by Vi

Client-side Fabric mod for **Hypixel SkyBlock** on **Minecraft 26.3** (Java 25). Mod id `modbyvi`,
package `vi.modid` (kept from the template on purpose), display name "Mod by Vi". Owner tests it in a Modrinth launcher profile
("Skyblock Enhanced") alongside IQ Addons, Devonian and Hypixel Mod API.

## Layout

The Gradle project is in `modid/`, not the repo root. Run every Gradle command from there.
For where things live, read `modid/CODE_MAP.md` first. When you give a helper a job, name the files to open.

```
modid/
  build.gradle, gradle.properties   versions: MC 26.3, Loom 1.17-SNAPSHOT, loader 0.19.5, Fabric API 0.170.0+26.3
  src/main/java/vi/modid/
    client/        entrypoint SkyHubClient (keybind Right Shift opens the menu), per-feature *Client and *Hud classes
    client/gui/    screens: SkyHubScreen (tabbed menu), FishingStatsScreen, ShardPlannerScreen, CrownSourcesScreen
    core/          Category (sidebar tabs), Feature, FeatureRegistry, Features (registers everything), Setting, ConfigManager
    hud/           HudManager / HudWidget / Panel, HudEditorScreen (drag + scroll to resize)
    skyblock/      shared helpers: ItemFeed, ItemPricer, SkyBlockLocation, Text
    mining/ diana/ fishing/ foraging/ hunting/ chocolate/ crystalhollows/ slayer/ misc/   one package per feature area
    render/        WorldRender (waypoints, lines)
  src/main/resources/
    fabric.mod.json
    assets/modbyvi/  lang, data json (mining_items.json, shard and sea-creature data + their MIT licence files)
  README_SETUP.md  user-facing notes per feature, debug toggles, config file names
```

New features: add a `Feature` in its area package, register it in `core/Features.java` under the right
`Category`, and register any HUD with `HudManager.register(new HudWidget(...).where(...).when(...))` so it shows in Edit HUD
and its Where / When filter.
Debug switches and test tools show on the Dev tab, not on the feature: end the setting's name with "(debug)", or add it with
`addDev(...)`. They stay fields of their own feature and save there. Never give a feature `Category.DEV`.
To hide particles, add a rule with `HiddenParticles.register(...)` and nowhere else, so the Dev tab's "Show All Hidden
Particles" switch brings them back. Never cancel the particle packet: other mods read it too.
Config files are written to the game's `config/skyhub_*.json`. Stats and trackers are kept per SkyBlock profile in
`config/skyhub_profiles/<profile id>/`: add the file name to `Profiles.FILES`, then call `Profiles.store(save, load)`, where load
asks `Profiles.file(name)` for the path and starts from empty. `TrackerFiles.bind` and `PeriodTracker` already do this.

## Branches

Only four long-lived branches. Changes move one way: your own branch, then `beta`, then `main`.

- One branch per owner: `virusflicks` for VirusFlicks, and `bolts` for Bolts. All of an owner's work goes on their own branch;
  don't start a new branch per feature, and don't push to the other owner's branch.
- `beta`: both owners' work combined, and the jar to test. Merge into it with a merge commit, never a squash.
  Nothing is written directly on `beta` except what is needed to make the two sides fit together.
- `main`: only what has been tested in game from `beta`, and only with VirusFlicks's go-ahead.
- After `beta` changes, merge `beta` back into your own branch before starting new work, so the two sides stay close.

## Build

- Windows (owner): `cd modid` then `gradlew.bat build`
- Linux/CI: `cd modid && ./gradlew build`
- Output: `modid/build/libs/modbyvi-<version>.jar` (ignore `-sources.jar`). Version is `mod_version` in gradle.properties.
- GitHub Actions (`.github/workflows/build.yml`) builds every push and PR and uploads the jar as an artifact,
  so the owner can download it from the Actions tab instead of building locally.
- There are no automated tests yet; a green `build` (compile) is the check. Real testing is in-game on Hypixel.

## Versions and patch notes (every release)

The game shows a "What's New" screen on the main menu with everything since the version the player last skipped.
So for every change that players will notice (new feature or bug fix), in the same push:

1. Raise `mod_version` in `modid/gradle.properties`: third number for fixes (0.2.1), middle number for features (0.3.0).
2. Add a new entry at the TOP of `modid/src/main/resources/assets/modbyvi/whats_new.json`
   with that `version`, a short `title` and `lines` in plain, basic language. Never delete older entries.
3. If another branch already used that number, take the next one when merging.

## Minecraft 26.x notes

- 26.x is unobfuscated: no mappings line in build.gradle, and dependencies use `implementation`, not `modImplementation`.
- APIs changed a lot from 1.21.x (GUI rendering, keybinds, world rendering). Check against the 26.3 sources
  Loom decompiles rather than older tutorials. The `minecraft-modding` skill covers these changes.
- Since 26.3 input goes through SDL, so key and mouse numbers differ from GLFW (left click is 1, not 0). Never write the
  numbers: use `InputConstants.KEY_*` and `InputConstants.MOUSE_BUTTON_*`. Wrong numbers compile but silently do nothing.
- A screen that handles `charTyped` itself must call `minecraft.textInputManager().startTextInput(this)` in `added()` and
  `stopTextInput(this)` in `removed()`, or no letters arrive.

## Rules for this mod

- Stay within Hypixel's rules: display and tracking only. No automation of player actions (no auto-click,
  auto-reparty, auto-kick, macros) and nothing that gives an unfair combat advantage.
- Respect other mods' licences. Only reuse code or data under a compatible licence and ship its licence file
  (see `assets/modbyvi/**/..._LICENSE.txt`). Ideas from other mods are fine; copied code is not unless licensed.
- Trackers must not count things that are not real drops (e.g. taking off armour or a Tiki Mask, moving items
  between inventory and storage). Guard against this whenever adding a tracker.
- Hypixel chat/tooltip wording is often unconfirmed. Add a debug-log toggle for new parsers so the owner can send
  `logs/latest.log` lines.

## Working with the owner

The owner is not a professional developer and works on Windows with IntelliJ and VS Code. Give click-by-click
steps for anything they must do, and prefer changes that land as a PR with a CI-built jar they can drop into the
Modrinth profile's mods folder.

## Debug helpers (remove at first big release)

Test Mode, the in-game Test Checklist and `modid/TEST_CHECKLIST.md` are temporary and get removed at the first big
public release. Until then, any Claude working on this repo, including the other owner's, does both for each new
parser of Hypixel text or menus:

1. Hook its debug log into Test Mode: gate it on the feature's own `Setting.Bool` whose id contains `debug`
   (Test Mode turns those on by itself). A log behind anything else checks `TestMode.on()` too. Start each line with a
   `[tag]` that is easy to search.
2. Add it to `modid/TEST_CHECKLIST.md` with that tag.

To remove it all, search for `REMOVE AT FIRST RELEASE`:

- Delete `core/TestMode.java`, `client/gui/TestChecklistScreen.java` and `modid/TEST_CHECKLIST.md`.
- Remove the marked lines in `core/Setting.java` (`Bool.get` and `Bool.saved`), `client/gui/SkyHubScreen.java`,
  `hud/ModSettingsFeature.java`, `client/SkyHubClient.java`, `client/DeathSaveClient.java` and `modid/build.gradle`.
- Delete this section.
