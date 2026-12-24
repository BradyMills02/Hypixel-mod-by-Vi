package vi.modid.minions;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Works out what a minion made between two looks at its storage. No game classes, so it can be checked on its own.
 *
 * An item that went up was made. An item that went down was collected or sold, which is not profit, unless a Super
 * Compactor used it up. Then what it was compacted into went up in the same look, and the used items are taken off
 * again: otherwise 160 raw items count once as raw and once more as the enchanted item they became.
 */
public final class MinionOutput {
    /**
     * Items a minion compacts into something not called "Enchanted X" (or "Enchanted X Block" after that).
     * Every step is a real crafting recipe, and every item is one minions are known to hold.
     */
    private static final String EXCEPTIONS = """
            Blaze Rod > Enchanted Blaze Powder > Enchanted Blaze Rod
            Cactus > Enchanted Cactus Green > Enchanted Cactus
            Sugar Cane > Enchanted Sugar > Enchanted Sugar Cane
            Crude Gabagool > Very Crude Gabagool
            Hemovibe > Hemoglass > Hemobomb
            Snowball > Snow Block
            Wheat > Enchanted Bread
            White Wool > Enchanted Wool
            Rabbit's Foot > Enchanted Rabbit Foot
            Enchanted Gold Ingot > Enchanted Gold Block
            Enchanted Iron Ingot > Enchanted Iron Block
            Enchanted Redstone Dust > Enchanted Redstone Block
            Enchanted Nether Quartz > Enchanted Quartz Block
            Enchanted Glowstone Dust > Enchanted Glowstone
            Enchanted Hard Stone > Concentrated Stone
            Enchanted Ice > Enchanted Packed Ice
            Enchanted Mycelium > Enchanted Mycelium Cube
            Enchanted Red Sand > Enchanted Red Sand Cube
            Enchanted Sulphur > Enchanted Sulphur Cube
            Enchanted Slimeball > Enchanted Slime Block
            Enchanted Magma Cream > Whipped Magma Cream
            Enchanted Ender Pearl > Absolute Ender Pearl
            Enchanted Nether Wart > Mutant Nether Wart
            Enchanted Melon Slice > Enchanted Melon
            Enchanted Pumpkin > Polished Pumpkin
            Enchanted Potato > Enchanted Baked Potato
            Enchanted Seeds > Box of Seeds
            Enchanted Egg > Super Enchanted Egg > Omega Enchanted Egg
            Enchanted Raw Porkchop > Enchanted Cooked Porkchop
            Enchanted Raw Mutton > Enchanted Cooked Mutton
            Enchanted Raw Cod > Enchanted Cooked Cod
            Enchanted Raw Salmon > Enchanted Cooked Salmon
            Enchanted Sponge > Enchanted Wet Sponge
            Enchanted Lily Pad > Condensed Lily Pad
            """;
    private static final Map<String, String> NEXT = new HashMap<>();
    static {
        for (String line : EXCEPTIONS.split("\n")) {
            String[] step = line.split(" > ");
            for (int i = 1; i < step.length; i++) NEXT.put(step[i - 1], step[i]);
        }
    }

    private MinionOutput() {}

    /** Item name -> how many more (made) or fewer (used up by compacting) there are. Collected items are left out. */
    public static Map<String, Long> between(Map<String, Integer> before, Map<String, Integer> now) {
        Map<String, Long> out = new HashMap<>();
        Set<String> items = new HashSet<>(before.keySet());
        items.addAll(now.keySet());
        for (String item : items) {
            long change = change(item, before, now);
            if (change > 0 || change < 0 && compacted(item, before, now)) out.put(item, change);
        }
        return out;
    }

    /** True if items are gone that were not compacted. */
    static boolean lost(Map<String, Integer> before, Map<String, Integer> now) {
        for (String item : before.keySet()) if (change(item, before, now) < 0 && !compacted(item, before, now)) return true;
        return false;
    }

    private static long change(String item, Map<String, Integer> before, Map<String, Integer> now) {
        return now.getOrDefault(item, 0) - before.getOrDefault(item, 0);
    }

    /** True if something this item is compacted into went up, at any step (raw, enchanted, enchanted block). */
    private static boolean compacted(String item, Map<String, Integer> before, Map<String, Integer> now) {
        String usual = !item.startsWith("Enchanted ") ? "Enchanted " + item : item.endsWith(" Block") ? null : item + " Block";
        return rose(usual, before, now) || rose(NEXT.get(item), before, now);
    }

    private static boolean rose(String item, Map<String, Integer> before, Map<String, Integer> now) {
        return item != null && (change(item, before, now) > 0 || compacted(item, before, now));
    }
}
