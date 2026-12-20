package vi.modid.dungeons;

import vi.modid.core.Setting;

/** Big on-screen alerts for dungeon moments. Display and sound only. */
public class DungeonAlertsFeature extends DungeonFeature {
    public final Setting.Bool keys = add(new Setting.Bool("keys", "Wither / Blood Key Picked Up", true));
    public final Setting.Bool bloodOpen = add(new Setting.Bool("blood_open", "Blood Door Opened", true));
    public final Setting.Bool watcherSpawned = add(new Setting.Bool("watcher_spawned", "Watcher Finished Spawning Blood Mobs", true));
    public final Setting.Bool bloodDone = add(new Setting.Bool("blood_done", "Blood Room Cleared (portal open)", true));
    public final Setting.Bool deaths = add(new Setting.Bool("deaths", "Teammate Died", true));
    public final Setting.Bool crypts = add(new Setting.Bool("crypts", "Crypt Reminder (fewer than 5 crypts)", true));
    public final Setting.Slider cryptMinutes = add(new Setting.Slider("crypt_minutes", "Crypt Reminder After (minutes, 0 = only at boss)", 0, 0, 10, 0.5));
    public final Setting.Bool chatToo = add(new Setting.Bool("chat_too", "Also Write Alerts In Chat", false));

    public DungeonAlertsFeature() {
        super("dungeon_alerts", "Dungeon Alerts",
                "On-screen alerts for key pickups, blood door, Watcher done spawning, blood cleared, teammate deaths "
                        + "and a crypt reminder when you reach the boss (or after N minutes) with fewer than 5 crypts.", "Run");
    }
}
