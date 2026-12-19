package vi.modid.dungeons;

import vi.modid.core.Setting;

/** Spirit Leap / Infinileap menu helper: class and alive/dead on each head, plus a party list beside the menu. */
public class LeapHelperFeature extends DungeonFeature {
    public final Setting.Bool tooltip = add(new Setting.Bool("tooltip", "Class On Each Head's Tooltip", true));
    public final Setting.Bool panel = add(new Setting.Bool("panel", "Party List Next To The Leap Menu", true));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 80, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 30, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));

    public LeapHelperFeature() {
        super("leap_helper", "Spirit Leap Helper (beta)",
                "In the Spirit Leap / Infinileap menu: each teammate's class (and DEAD) on their head, and a party "
                        + "list by class next to the menu so you can find the Mage or Healer fast.", "Party");
    }
}
