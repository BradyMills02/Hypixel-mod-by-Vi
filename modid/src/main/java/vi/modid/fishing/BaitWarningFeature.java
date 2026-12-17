package vi.modid.fishing;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** Warns while you fish when you have no bait left, or only a little. Display and sound only. */
public class BaitWarningFeature extends Feature {
    public final Setting.Slider lowAt = add(new Setting.Slider("low_at", "Low Bait Warning At (or below)", 20, 1, 200, 1));
    public final Setting.Bool warnNone = add(new Setting.Bool("warn_none", "Warn When You Have No Bait", true));
    public final Setting.Bool screen = add(new Setting.Bool("screen", "Big On-Screen Alert", true));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Sound", true));
    public final Setting.Bool panel = add(new Setting.Bool("panel", "Small 'Bait Left' Panel While Fishing", true));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 50, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 70, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));

    public BaitWarningFeature() {
        super("bait_warning", "Bait Warning",
                "Alerts you while fishing when your bait runs low or out, and shows how much bait you have left.",
                Category.FISHING);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
