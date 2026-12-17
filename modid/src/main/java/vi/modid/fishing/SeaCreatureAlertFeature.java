package vi.modid.fishing;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.List;

/**
 * Big on-screen alert and sound when you fish up a rare sea creature (Thunder, Jawbus, Water Hydra...), with an optional
 * Double Hook alert. Uses the same sea creature list as the Fishing Tracker. Display and sound only.
 */
public class SeaCreatureAlertFeature extends Feature {
    public static final List<String> WHICH = List.of("Rare Only", "Legendary+", "Epic+", "Every Creature");

    public final Setting.Choice which = add(new Setting.Choice("which", "Alert For", WHICH, "Rare Only"));
    public final Setting.Bool screen = add(new Setting.Bool("screen", "Big On-Screen Alert", true));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Sound", true));
    public final Setting.Bool chat = add(new Setting.Bool("chat", "Chat Line With Catches Since Last One", true));
    public final Setting.Bool doubleHook = add(new Setting.Bool("double_hook", "Alert On Double Hook", true));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Matched Catch Lines (debug)", false));

    public SeaCreatureAlertFeature() {
        super("sea_creature_alert", "Sea Creature Alert",
                "Big alert + sound when you catch a rare sea creature (or a Double Hook), and how many catches it took.",
                Category.FISHING);
    }
}
