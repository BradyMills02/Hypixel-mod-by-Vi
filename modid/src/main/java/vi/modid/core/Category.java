package vi.modid.core;

import java.util.List;

/**
 * Sidebar tabs. To add a subcategory (e.g. for Misc), just list it in the constructor,
 * then give features that subcategory name.
 */
public enum Category {
    GENERAL("Mod Settings"),
    FARMING("Farming"),
    FISHING("Fishing"),
    MINING("Mining"),
    FORAGING("Foraging"),
    ENCHANTING_ALCHEMY("Enchanting & Alchemy"),
    HUNTING("Hunting"),
    COMBAT("Combat", "Slayers", "Kuudra"),
    DUNGEONS("Dungeons"),
    PRIVATE_ISLAND("Private Island"),
    RIFT("Rift"),
    MISC("Misc", "Diana", "Chocolate Factory", "Drops", "Party", "Chat", "Waypoints", "Calendar", "Items");

    private final String displayName;
    private final List<String> subcategories;

    Category(String displayName, String... subcategories) {
        this.displayName = displayName;
        this.subcategories = List.of(subcategories);
    }

    public String displayName() { return displayName; }
    public List<String> subcategories() { return subcategories; }
}
