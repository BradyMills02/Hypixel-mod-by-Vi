package vi.modid.itemsearch;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** A list of items you want, shown beside your inventory. */
public class ShoppingListFeature extends Feature {
    public final Setting.Action add;

    public ShoppingListFeature(Runnable openPicker) {
        super("shopping_list", "Shopping List",
                "Items you want, shown on the left while your inventory or a chest is open. It counts what you have "
                        + "from your inventory and Item Search. Click a Bazaar item's name to open it in the Bazaar.",
                Category.ITEMS_PETS);
        add = add(new Setting.Action("add", "Add Items", "Open", openPicker));
        setEnabled(true);
    }
}
