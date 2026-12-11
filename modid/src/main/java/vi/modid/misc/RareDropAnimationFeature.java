package vi.modid.misc;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.List;

/**
 * Plays the Totem of Undying pop-up animation when you get a rare drop, showing the dropped item instead of a totem.
 */
public class RareDropAnimationFeature extends Feature {
    public static final List<String> LEVELS = List.of("RARE DROP and up", "VERY RARE and up", "CRAZY RARE and up", "INSANE only");
    public static final List<String> MIN_RARITY = List.of("Any", "Uncommon", "Rare", "Epic", "Legendary", "Mythic");

    public final Setting.Choice level = add(new Setting.Choice("level", "Drop Messages", LEVELS, "RARE DROP and up"));
    public final Setting.Choice minRarity = add(new Setting.Choice("min_rarity", "Minimum Item Rarity", MIN_RARITY, "Epic"));
    public final Setting.Bool pets = add(new Setting.Bool("pets", "Pet Drops (any rarity)", true));
    public final Setting.Choice treasure = add(new Setting.Choice("treasure", "Fishing Treasure",
            List.of("Off", "OUTSTANDING only", "GREAT and up", "All"), "OUTSTANDING only"));
    public final Setting.Choice trophies = add(new Setting.Choice("trophies", "Trophy Fish / Frogs",
            List.of("Off", "DIAMOND only", "GOLD and up", "All"), "DIAMOND only"));
    public final Setting.Bool treeGift = add(new Setting.Bool("tree_gift", "Tree Gift Bonus Drops", true));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Play Totem Sound", true));
    public final Setting.Slider volume = add(new Setting.Slider("volume", "Sound Volume", 0.6, 0.1, 1.0, 0.1));
    public final Setting.Action test = add(new Setting.Action("test", "Test With Held Item", "Play",
            () -> vi.modid.client.RareDropAnimationClient.test()));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Drops (debug)", false));

    public RareDropAnimationFeature() {
        super("rare_drop_animation", "Rare Drop Animation",
                "The Totem of Undying pop-up for rare drops - showing the item you got instead of a totem.",
                Category.MISC, "Drops");
    }

    /** 1..4: the lowest drop-message level that plays. */
    public int minLevel() { return LEVELS.indexOf(level.get()) + 1; }

    /** -1 = any rarity, else index into Text.RARITIES (1 = UNCOMMON ...). */
    public int minRarityRank() { int i = MIN_RARITY.indexOf(minRarity.get()); return i <= 0 ? -1 : i; }
}
