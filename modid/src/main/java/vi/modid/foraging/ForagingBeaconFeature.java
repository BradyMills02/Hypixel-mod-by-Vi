package vi.modid.foraging;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.List;

/**
 * Reminds you when the Galatea foraging beacon (Moonglade Beacon) buff wears off, and optionally when the beacon can be
 * tuned again. Reads the tab list beacon widget. Display and sound only: you tune the beacon yourself.
 */
public class ForagingBeaconFeature extends Feature {
    public static final String EVERY_STACK = "Every Stack Lost", ALL_GONE = "All Stacks Gone";

    public final Setting.Choice when = add(new Setting.Choice("when", "Remind Me When", List.of(EVERY_STACK, ALL_GONE), EVERY_STACK));
    public final Setting.Slider lead = add(new Setting.Slider("lead", "Early Warning Before It Wears Off (s, 0 = off)", 30, 0, 300, 5));
    public final Setting.Slider stackMinutes = add(new Setting.Slider("stack_minutes", "One Stack Lasts (min)", 20, 1, 60, 1));
    public final Setting.Bool ready = add(new Setting.Bool("ready", "Also Tell Me When I Can Tune It Again", true));
    public final Setting.Bool screen = add(new Setting.Bool("screen", "Big On-Screen Popup", true));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Sound", true));
    public final Setting.Bool hud = add(new Setting.Bool("hud", "Show Beacon Panel", true));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Beacon Tab Lines (debug)", false));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 2, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 60, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 2.0, 0.1));

    public ForagingBeaconFeature() {
        super("foraging_beacon", "Beacon Reminder",
                "Popup when your foraging beacon (Moonglade Beacon) stacks wear off, a warning shortly before, and "
                        + "a heads-up when it can be tuned again. Reads the tab list beacon widget (turn it on in /widgets).",
                Category.FORAGING);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
