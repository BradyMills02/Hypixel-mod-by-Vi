package vi.modid.dungeons;

import vi.modid.core.Setting;

/** One switch that makes every dungeon feature write the Hypixel lines it reads into logs/latest.log. */
public class DungeonDebugFeature extends DungeonFeature {
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Dungeon Chat, Tab & Menu Lines (debug)", false));

    public DungeonDebugFeature() {
        super("dungeon_debug", "Dungeon Debug Log",
                "Writes the dungeon chat, tab list and menu lines the dungeon features read into logs/latest.log, "
                        + "tagged [dungeon]. Turn on if something doesn't trigger and send Claude those lines.", null);
        settingsOnly();
    }
}
