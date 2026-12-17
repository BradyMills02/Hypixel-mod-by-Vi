package vi.modid.party;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.List;

/**
 * Misc > Party > Party Glow: gives the players in your party a coloured glowing outline (the same
 * outline vanilla's Glowing effect uses) so they are easy to spot in a crowd.
 *
 * Display only. By default a party member only glows while you can actually see them; "Through Walls"
 * is an opt-in toggle because Hypixel has not said whether seeing players behind blocks is allowed.
 */
public class PartyGlowFeature extends Feature {
    public static final List<String> COLOURS = List.of("Green", "Aqua", "Yellow", "Gold", "Pink", "White", "Red", "Blue");

    public final Setting.Choice colour = add(new Setting.Choice("colour", "Glow Colour", COLOURS, "Aqua"));
    public final Setting.Bool throughWalls = add(new Setting.Bool("through_walls",
            "Glow Through Walls (use at your own risk, Hypixel hasn't said if it's allowed)", false));
    public final Setting.Slider maxDistance = add(new Setting.Slider("max_dist", "Max Distance (blocks, 0 = no limit)", 0, 0, 200, 5));
    public final Setting.Bool chatNotes = add(new Setting.Bool("chat_notes", "Say In Chat When The Party List Changes", false));
    public final Setting.Action refresh = add(new Setting.Action("refresh", "Re-read Party Now", "Refresh", PartyTracker::requestRefreshNow));
    public final Setting.Action clear = add(new Setting.Action("clear", "Forget Party List", "Clear", PartyTracker::clear));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Party Messages (debug)", false));

    public PartyGlowFeature() {
        super("party_glow", "Party Glow",
                "Party members get a coloured glowing outline so you can find them easily.",
                Category.MISC, "Party");
        setEnabled(true);
    }

    /** RGB for the chosen colour (vanilla chat colour values). */
    public int rgb() {
        return switch (colour.get()) {
            case "Green" -> 0x55FF55;
            case "Yellow" -> 0xFFFF55;
            case "Gold" -> 0xFFAA00;
            case "Pink" -> 0xFF55FF;
            case "White" -> 0xFFFFFF;
            case "Red" -> 0xFF5555;
            case "Blue" -> 0x5555FF;
            default -> 0x55FFFF;
        };
    }
}
