package vi.modid.diana;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/**
 * Events > Diana > Diana Mob Highlight: gives Diana mobs you can see the vanilla glowing outline, around the model.
 * By default only your own, picked out by the "Spawned by: <you>" line under the mob's nametag. Never through walls.
 */
public class DianaHighlightFeature extends Feature {
    public final Setting.Bool onlyMine = add(new Setting.Bool("only_mine", "Only Highlight My Mobs", true));
    public final Setting.Bool showName = add(new Setting.Bool("show_name", "Show Mob Name Above It", false));
    public final Setting.Bool hideLynxParticles = add(new Setting.Bool("hide_lynx_particles",
            "Hide Angry Particles On The Glowing Lynx", true));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Mob / Spawned By Lines (debug)", false));

    public DianaHighlightFeature() {
        super("diana_highlight", "Diana Mob Highlight",
                "Your Diana mobs glow while in view. Common to rare: white, green, blue, purple, then cyan for Sphinx, Inquisitor, Manticore and King Minos. For Siamese Lynxes, only the one you can hit glows. Other players' mobs are grey.",
                Category.EVENTS, "Diana");
        setEnabled(true);
    }

    /**
     * Outline colour (RGB) by how often burrows give the mob. Spawn weights: 1000 Minos Hunter and Siamese Lynxes,
     * 800 Nymph and Bull, 600 Harpy and Gaia, 400 Minotaur and Champion, then the elusive ones: 75 Sphinx and
     * Inquisitor, 15 Manticore and King Minos.
     */
    public static int rgb(String mob) {
        return switch (mob) {
            case "Sphinx", "Minos Inquisitor", "Manticore", "King Minos" -> 0x55FFFF;
            case "Minotaur", "Minos Champion" -> 0xC050FF;
            case "Harpy", "Gaia Construct" -> 0x5577FF;
            case "Stranded Nymph", "Cretan Bull" -> 0x55FF55;
            default -> 0xFFFFFF;
        };
    }
}
