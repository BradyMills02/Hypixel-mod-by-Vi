package vi.modid.alerts;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/**
 * Where the big on-screen alerts appear (rare sea creature, slayer boss spawned, no bait...), and how loud their sound is.
 * Every feature that alerts has its own on/off switches; this only holds the shared look.
 */
public class AlertsFeature extends Feature {
    public final Setting.Slider volume = add(new Setting.Slider("volume", "Alert Sound Volume", 1.0, 0.0, 2.0, 0.1));
    public final Setting.Slider seconds = add(new Setting.Slider("seconds", "Alert Stays On Screen (s)", 3, 1, 10, 0.5));
    public final Setting.Action test = add(new Setting.Action("test", "Try An Alert", "Show", () -> Alerts.show("Test alert!", 0xFFFFD54F, true)));
    public final Setting.Group layout = add(new Setting.Group("layout", "Alert Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Alert X (%)", 50, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Alert Y (%)", 30, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Alert Size", 2.5, 0.5, 3.0, 0.1));

    public AlertsFeature() {
        super("alerts", "On-Screen Alerts",
                "Position, size and sound volume of the big alerts other features show. Move it in Edit HUD too.",
                Category.GENERAL);
        settingsOnly();
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
