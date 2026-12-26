package vi.modid.mining;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** What is in your forge and how long is left, with an alert when something is ready. */
public class ForgeTimersFeature extends Feature {
    public final Setting.Bool alert = add(new Setting.Bool("alert", "Alert When Ready", true));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 52, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Forge Lines (debug)", false));

    public ForgeTimersFeature() {
        super("forge_timers", "Forge Timers",
                "Shows what is in each forge slot and the time left, and tells you when something is ready. Open The Forge "
                        + "once to read it. The tab list's Forges widget also updates it, if you have it on.",
                Category.MINING);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
