package vi.modid.diana;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/**
 * Events > Diana > Diana Mob Highlight: outlines Diana mobs you can see. By default only your own, picked out by the
 * "Spawned by: <you>" line under the mob's nametag. Never drawn through walls.
 */
public class DianaHighlightFeature extends Feature {
    public final Setting.Bool onlyMine = add(new Setting.Bool("only_mine", "Only Highlight My Mobs", true));
    public final Setting.Bool showName = add(new Setting.Bool("show_name", "Show Mob Name Above It", false));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Mob / Spawned By Lines (debug)", false));

    public DianaHighlightFeature() {
        super("diana_highlight", "Diana Mob Highlight",
                "Outlines your Diana mobs while they're in view. Turn off \"Only Highlight My Mobs\" to outline everyone's (others are grey).",
                Category.EVENTS, "Diana");
        setEnabled(true);
    }
}
