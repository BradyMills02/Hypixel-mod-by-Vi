package vi.modid.diana;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.tracker.TrackerUi;
import vi.modid.tracker.Views;

/** Events > Diana > Burrow Speed: burrows per hour now against your best, and where the time goes. Display only. */
public class BurrowSpeedFeature extends Feature {
    public final Setting.Bool darkBox = add(new Setting.Bool("dark_box", "Dark Box Behind Panel", true));
    public final Setting.Bool showTravel = add(new Setting.Bool("show_travel", "Show My Travel Speed", true));
    public final Setting.Slider idle = add(TrackerUi.idleSlider());
    public final Setting.Choice view = add(TrackerUi.view("view", Views.SESSION));
    public final Setting.Action resetBest;
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 75, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));

    public BurrowSpeedFeature(Runnable onResetBest) {
        super("diana_burrow_speed", "Burrow Speed",
                "Your burrows per hour now against your best, and how long you spend traveling, fighting, searching and digging. Needs the Burrow Finder.",
                Category.EVENTS, "Diana");
        resetBest = add(new Setting.Action("reset_best", "Best Burrows per Hour", "Reset", onResetBest).askFirst());
        setEnabled(true);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
