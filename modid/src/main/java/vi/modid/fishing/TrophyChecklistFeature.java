package vi.modid.fishing;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.List;

/**
 * Trophy fish checklist: every trophy fish with how many Bronze / Silver / Gold / Diamond you've caught, from the
 * Fishing Tracker's all-time numbers (so only catches since Mod by Vi started tracking). Shows on the Crimson Isle while
 * the fishing panels are up.
 */
public class TrophyChecklistFeature extends Feature {
    public static final List<String> FISH = List.of("Blobfish", "Flyfish", "Golden Fish", "Gusher", "Karate Fish", "Lava Horse",
            "Mana Ray", "Moldfin", "Obfuscated 1", "Obfuscated 2", "Obfuscated 3", "Skeleton Fish", "Slugfish", "Soul Fish",
            "Steaming-Hot Flounder", "Sulphur Skitter", "Vanille", "Volcanic Stonefish");
    public static final List<String> TIERS = List.of("BRONZE", "SILVER", "GOLD", "DIAMOND");

    public final Setting.Bool onlyMissing = add(new Setting.Bool("only_missing", "Only List Fish Still Missing A Tier", true));
    public final Setting.Bool anywhere = add(new Setting.Bool("anywhere", "Show Outside The Crimson Isle Too", false));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 90, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 0.8, 0.5, 3.0, 0.1));

    public TrophyChecklistFeature() {
        super("trophy_checklist", "Trophy Fish Checklist",
                "Bronze/Silver/Gold/Diamond caught for every trophy fish, so you can see which tiers you're still missing.",
                Category.FISHING);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
