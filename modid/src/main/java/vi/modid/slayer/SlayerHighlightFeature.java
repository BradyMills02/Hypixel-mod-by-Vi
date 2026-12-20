package vi.modid.slayer;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/**
 * Combat > Slayers > Slayer Boss Highlight: outlines slayer bosses (every slayer type). By default only
 * the bosses you spawned yourself, picked out by the "Spawned by: <you>" line Hypixel puts under each boss.
 * The Tier V Sven (Packmaster Soul) is left to the Sven T5 Helper when that is on, so it isn't boxed twice.
 */
public class SlayerHighlightFeature extends Feature {
    public final Setting.Bool onlyMine = add(new Setting.Bool("only_mine", "Only Highlight My Bosses", true));
    public final Setting.Bool showName = add(new Setting.Bool("show_name", "Show Boss Name Above It", false));
    public final Setting.Bool throughWalls = add(new Setting.Bool("through_walls", "Show Through Walls", true));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Boss / Spawned By Lines (debug)", false));

    public SlayerHighlightFeature() {
        super("slayer_highlight", "Slayer Boss Highlight",
                "Outlines slayer bosses. With \"Only Highlight My Bosses\" on, other players' bosses are left alone.",
                Category.COMBAT, "Slayers");
        setEnabled(true);
    }
}
