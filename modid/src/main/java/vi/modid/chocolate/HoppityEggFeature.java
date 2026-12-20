package vi.modid.chocolate;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** Alert when a Hoppity's Hunt egg appears, so you don't miss one. Display and sound only. */
public class HoppityEggFeature extends Feature {
    public final Setting.Bool screen = add(new Setting.Bool("screen", "Big On-Screen Alert", true));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Sound", true));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Hoppity Chat Lines (debug)", false));

    public HoppityEggFeature() {
        super("hoppity_egg_alert", "Hoppity Egg Alert",
                "Big alert + sound when a Hoppity's Hunt egg (Breakfast, Lunch, Dinner...) appears.",
                Category.EVENTS, "Chocolate Factory");
    }
}
