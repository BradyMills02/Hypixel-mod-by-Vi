package vi.modid.pets;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** Your active pet and its level progress, in a small HUD panel. */
public class PetDisplayFeature extends Feature {
    public final Setting.Bool alertLevel = add(new Setting.Bool("alert_level", "Alert When Your Pet Levels Up", true));
    public final Setting.Bool xpRate = add(new Setting.Bool("xp_rate", "Show Pet XP Per Hour And Time To Max", false));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 20, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log The Tab List Pet Lines (debug)", false));

    public PetDisplayFeature() {
        super("pet_display", "Active Pet Display",
                "Shows your active pet and its XP progress, with a level-up alert. The XP comes from the tab list's Pet widget "
                        + "(turn it on with /widget). Without it you still see the pet you last equipped.",
                Category.ITEMS_PETS);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
