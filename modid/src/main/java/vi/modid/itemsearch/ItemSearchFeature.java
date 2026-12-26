package vi.modid.itemsearch;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** Remembers what is in your menus and island chests, so you can look an item up later. */
public class ItemSearchFeature extends Feature {
    public final Setting.Keybind key = add(new Setting.Keybind("open_key", "Open Search Key"));
    public final Setting.Choice priceSource = add(new Setting.Choice("price_source", "Price Source",
            java.util.List.of("Bazaar Sell Offer", "Bazaar Instant Sell", "NPC Sell"), "Bazaar Sell Offer"));
    public final Setting.Action forget;
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Sack Updates (debug)", false));

    public ItemSearchFeature(Runnable forgetAll) {
        super("item_search", "Item Search",
                "Press O or type /lodestone search to find any item you own. The mod learns a place when you open it: "
                        + "ender chest, backpacks, sacks, wardrobe, accessory bag, vault and chests on your island. "
                        + "Sack counts then follow the [Sacks] messages, so keep Sack Notifications on. "
                        + "Clicking an item only lights it up, you still open the place yourself.",
                Category.ITEMS_PETS);
        forget = add(new Setting.Action("forget", "Remembered Items", "Forget All", forgetAll).askFirst());
        setEnabled(true);
    }
}
