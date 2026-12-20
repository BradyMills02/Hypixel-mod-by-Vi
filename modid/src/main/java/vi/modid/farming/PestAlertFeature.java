package vi.modid.farming;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** Alerts you when pests spawn in your Garden, naming the plot. Display and sound only. */
public class PestAlertFeature extends Feature {
    public final Setting.Bool screen = add(new Setting.Bool("screen", "Big On-Screen Alert", true));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Sound", true));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Pest Chat Lines (debug)", false));

    public PestAlertFeature() {
        super("pest_alert", "Pest Alert",
                "Big alert + sound when pests spawn in your Garden, with the plot number.",
                Category.FARMING);
    }
}
