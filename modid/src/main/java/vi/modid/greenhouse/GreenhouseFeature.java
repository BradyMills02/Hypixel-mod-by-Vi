package vi.modid.greenhouse;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.List;

/** Greenhouse Planner: plan layouts, see which mutations are worth growing, and a guide on the real slots. Display only. */
public class GreenhouseFeature extends Feature {
    public final Setting.Action open;
    public final Setting.Bool guide = add(new Setting.Bool("guide", "Show The Layout In Your Greenhouse", true));
    public final Setting.Bool guideList = add(new Setting.Bool("guide_list", "Panel With What Is Still Missing", true));
    public final Setting.Slider alpha = add(new Setting.Slider("alpha", "How Solid The Shown Plants Are (%)", 55, 20, 100, 5));
    public final Setting.Slider visit = add(new Setting.Slider("visit", "Hours Between Your Harvests (For Profit)", 12, 1, 48, 1));
    public final Setting.Number fortune = add(new Setting.Number("fortune", "Your Farming Fortune (For Profit)", 1000, 0, 10000));
    public final Setting.Choice prices = add(new Setting.Choice("prices", "Sell Crops By",
            List.of("Sell Offer", "Instant Sell"), "Instant Sell"));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Greenhouse Plants And Menus (debug)", false));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 2, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 30, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));

    public GreenhouseFeature(Runnable openScreen) {
        super("greenhouse_planner", "Greenhouse Planner",
                "Plan your greenhouse, see which mutations are worth growing and what you need for them, then follow the "
                        + "plan on the real slots. Also opens with /lodestone greenhouse.",
                Category.FARMING);
        open = add(new Setting.Action("open", "Greenhouse Planner", "Open", openScreen));
        setEnabled(true);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
