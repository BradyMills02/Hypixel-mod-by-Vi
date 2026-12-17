package vi.modid.items;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** Adds Bazaar and NPC prices to item tooltips. Prices come from Hypixel's public Bazaar API and item list. */
public class PriceTooltipFeature extends Feature {
    public final Setting.Bool bazaar = add(new Setting.Bool("bazaar", "Show Bazaar Price (instant buy / instant sell)", true));
    public final Setting.Bool npc = add(new Setting.Bool("npc", "Show NPC Sell Price", true));
    public final Setting.Bool stack = add(new Setting.Bool("stack", "Also Show Whole-Stack Value", true));

    public PriceTooltipFeature() {
        super("price_tooltip", "Item Price Tooltip",
                "Bazaar instant-buy / instant-sell and NPC sell price on item tooltips, for one item and for the stack.",
                Category.MISC, "Items");
    }
}
