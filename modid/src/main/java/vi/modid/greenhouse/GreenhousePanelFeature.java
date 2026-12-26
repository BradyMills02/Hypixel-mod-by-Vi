package vi.modid.greenhouse;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** Greenhouse Panel: when the greenhouse grows next, what is ready and what needs water, with alerts. Display only. */
public class GreenhousePanelFeature extends Feature {
    public final Setting.Bool everywhere = add(new Setting.Bool("everywhere", "Show Outside The Garden Too", false));
    public final Setting.Bool growthAlert = add(new Setting.Bool("growth_alert", "Alert When The Greenhouse Grows", true));
    public final Setting.Bool readyAlert = add(new Setting.Bool("ready_alert", "Alert When A Checked Plant Is Ready", true));
    public final Setting.Bool waterAlert = add(new Setting.Bool("water_alert", "Alert When A Checked Plant Needs Water", true));
    public final Setting.Slider waterMinutes = add(new Setting.Slider("water_minutes", "Water Alert This Long Before It Is Dry (min)", 30, 0, 240, 5));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Sound", true));
    public final Setting.Action forget;
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 80, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 60, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));

    public GreenhousePanelFeature(Runnable forgetPlants) {
        super("greenhouse_panel", "Greenhouse Panel",
                "Shows when your greenhouse grows next, which plants are ready and which need water. It learns this when "
                        + "you right-click plants with the Plant Diagnostics Tool.",
                Category.FARMING);
        forget = add(new Setting.Action("forget", "Forget Checked Plants", "Forget", forgetPlants).askFirst());
        setEnabled(true);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
