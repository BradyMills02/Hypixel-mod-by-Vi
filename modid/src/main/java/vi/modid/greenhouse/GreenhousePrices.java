package vi.modid.greenhouse;

import vi.modid.core.Features;
import vi.modid.diana.SkyBlockItems;
import vi.modid.skyblock.ItemPricer;

/** What greenhouse crops sell for and what plants cost, from the live Bazaar and NPC prices. */
public final class GreenhousePrices {
    private GreenhousePrices() {}

    /** Coins for one harvested crop: the Bazaar after tax or the NPC, whichever pays more. -1 if neither is known. */
    public static double sell(String crop) {
        String id = Plant.cropItemId(crop);
        boolean offer = Features.GREENHOUSE.prices.get().equals("Sell Offer");
        double bazaar = ItemPricer.bazaar().price(id, offer) * (1 - Features.MOD_SETTINGS.taxFraction());
        SkyBlockItems.Info info = ItemPricer.items().byId(id);
        double best = Math.max(bazaar, info == null ? 0 : info.npcPrice());
        return best > 0 ? best : -1;
    }

    /** Coins to buy one of these to plant right now, 0 if the Bazaar doesn't have it. */
    public static double buy(Plant p) {
        double price = ItemPricer.bazaar().instantBuy(p.itemId());
        // seeds that aren't sold are crafted from the crop
        if (price <= 0 && !p.mutation()) price = ItemPricer.bazaar().instantBuy(Plant.cropItemId(p.id()));
        return Math.max(0, price);
    }
}
