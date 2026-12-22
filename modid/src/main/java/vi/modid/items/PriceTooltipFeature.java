package vi.modid.items;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.List;

/** Adds Bazaar and NPC prices to item tooltips. Prices come from Hypixel's public Bazaar API and item list. */
public class PriceTooltipFeature extends Feature {
    public final Setting.Bool bazaar = add(new Setting.Bool("bazaar", "Show Bazaar Price (instant buy / instant sell)", true));
    public final Setting.Bool npc = add(new Setting.Bool("npc", "Show NPC Sell Price", true));
    public final Setting.Bool stack = add(new Setting.Bool("stack", "Also Show Whole-Stack Value", true));

    public final Setting.Bool breakdown = add(new Setting.Bool("breakdown",
            "Show Price Breakdown Beside The Inventory For The Hovered Item", true));
    public final Setting.Choice side = add(new Setting.Choice("breakdown_side", "Breakdown Panel Side",
            List.of("Left", "Right"), "Left"));
    public final Setting.Bool xpLevels = add(new Setting.Bool("xp_levels", "Show XP Levels Needed Per Enchant + Total", true));
    public final Setting.Bool xpBottles = add(new Setting.Bool("xp_bottles", "Show Experience Bottle Cost For That XP", true));
    public final Setting.Choice bottleChoice = add(new Setting.Choice("xp_bottle_type", "Bottle To Price XP With",
            List.of("Cheapest", "Grand", "Titanic", "Colossal"), "Cheapest"));
    public final Setting.Bool debug = add(new Setting.Bool("breakdown_debug",
            "Debug: log the hidden item data of hovered items (send logs/latest.log)", false));

    public PriceTooltipFeature() {
        super("price_tooltip", "Item Price Tooltip",
                "Bazaar instant-buy / instant-sell and NPC sell price on item tooltips, plus a panel beside the inventory "
                        + "breaking down what the hovered item's upgrades cost, the XP levels its enchants need and what that XP costs in Experience Bottles.",
                Category.ITEMS_PETS);
    }
}
