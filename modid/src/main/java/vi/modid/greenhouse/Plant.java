package vi.modid.greenhouse;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One thing that can stand in a greenhouse slot: a normal crop or a mutation.
 *
 * @param needs    for a mutation, how many of the slots around it each ingredient has to cover
 * @param stages   growth stages until it can be harvested, 0 = ready the moment it appears
 * @param lifeUses how many mutations it helps to make before it can die, 0 = it never dies
 * @param weight   chance to appear per growth cycle, in percent when nothing else can appear there
 * @param special  how it is made when it has no normal recipe, otherwise ""
 */
public record Plant(String id, String name, boolean mutation, int size, String ground, Map<String, Integer> needs,
                    int stages, int lifeUses, double weight, String special, boolean water, Set<String> good,
                    Set<String> bad, Map<String, Double> drops, List<String> notes) {

    /** Needs nothing at all around it. */
    public boolean alone() { return special.equals("requires_zero_adjacent"); }

    /** Appears when every good effect reaches an empty spot. */
    public boolean allEffects() { return special.equals("all_positive_crop_effects"); }

    /** Appears by itself from what stands around it, so a layout can be suggested for it. */
    public boolean sprouts() { return mutation && (!needs.isEmpty() || alone()); }

    /** The slots touching it, corners included. */
    public int ring() { return 4 * size + 4; }

    /** SkyBlock id of the item you put in the slot. */
    public String itemId() {
        return switch (id) {
            case "wheat" -> "SEEDS";
            case "potato" -> "POTATO_ITEM";
            case "carrot" -> "CARROT_ITEM";
            case "pumpkin" -> "PUMPKIN_SEEDS";
            case "melon" -> "MELON_SEEDS";
            case "cocoa_beans" -> "INK_SACK:3";
            case "nether_wart" -> "NETHER_STALK";
            case "sunflower" -> "DOUBLE_PLANT";
            case "fire" -> "FLINT_AND_STEEL";
            default -> id.toUpperCase(java.util.Locale.ROOT);
        };
    }

    /** SkyBlock id of a harvested crop. */
    public static String cropItemId(String crop) {
        return switch (crop) {
            case "wheat" -> "WHEAT";
            case "potato" -> "POTATO_ITEM";
            case "carrot" -> "CARROT_ITEM";
            case "cocoa_beans" -> "INK_SACK:3";
            case "nether_wart" -> "NETHER_STALK";
            case "sunflower" -> "DOUBLE_PLANT";
            default -> crop.toUpperCase(java.util.Locale.ROOT);
        };
    }

    public static String groundName(String ground) {
        return switch (ground) {
            case "sand" -> "Sand";
            case "soul_sand" -> "Soul Sand";
            case "mycelium" -> "Mycelium";
            case "netherrack" -> "Netherrack";
            case "end_stone" -> "End Stone";
            default -> "Farmland";
        };
    }

    public static String groundItemId(String ground) {
        return switch (ground) {
            case "sand" -> "SAND";
            case "soul_sand" -> "SOUL_SAND";
            case "mycelium" -> "MYCEL";
            case "netherrack" -> "NETHERRACK";
            case "end_stone" -> "ENDER_STONE";
            default -> "";
        };
    }
}
