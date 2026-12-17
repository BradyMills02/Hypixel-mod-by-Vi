package vi.modid.mining;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/**
 * Commissions and Powder from Hypixel's tab list in a HUD panel, with powder gained this session and powder per hour.
 * The tab list widgets must be turned on in Hypixel's /tab settings (they are by default in the mining islands).
 */
public class MiningInfoFeature extends Feature {
    public final Setting.Bool commissions = add(new Setting.Bool("commissions", "Show Commissions", true));
    public final Setting.Bool powder = add(new Setting.Bool("powder", "Show Powder + Powder/Hour", true));
    public final Setting.Slider pauseAfter = add(new Setting.Slider("pause_after", "Powder Rate Pauses After (min idle)", 2, 1, 15, 1));
    public final Setting.Action reset = add(new Setting.Action("reset", "Powder Session", "Reset", () -> resetRequested = true));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 60, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Tab List Sections (debug)", false));

    public volatile boolean resetRequested;

    public MiningInfoFeature() {
        super("mining_info", "Commissions & Powder",
                "Your commissions and powder from the tab list in one panel, plus powder gained and powder per hour.",
                Category.MINING);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
