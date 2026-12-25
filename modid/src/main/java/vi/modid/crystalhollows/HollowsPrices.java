package vi.modid.crystalhollows;

import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.LowestBinPrices;

import java.util.Locale;

/** Prices for what chests and nucleus runs give: your own price, the Bazaar, then the lowest auction. */
final class HollowsPrices {
    private HollowsPrices() {}

    static void tick() {
        ItemPricer.tickShared();
        LowestBinPrices.SHARED.tick();
    }

    /** Coins one brings in when sold, after Bazaar tax. 0 if unknown. */
    static double sell(ItemPricer pricer, String name) {
        return each(pricer, name, vi.modid.core.Features.MOD_SETTINGS.taxFraction());
    }

    /** Coins one costs to buy, 0 if unknown. */
    static double buy(ItemPricer pricer, String name) { return each(pricer, name, 0); }

    private static double each(ItemPricer pricer, String name, double tax) {
        String n = name;
        if (n.endsWith(" Essence")) { // sold on the Bazaar as ESSENCE_GOLD, not under its shown name
            String id = "ESSENCE_" + n.substring(0, n.length() - 8).toUpperCase(Locale.ROOT);
            ItemPricer.Price own = pricer.price(n, true, 0, false);
            if (own.source() == ItemPricer.Source.MANUAL) return own.each();
            return ItemPricer.bazaar().hasPrice(id, true) ? ItemPricer.bazaar().price(id, true) * (1 - tax) : 0;
        }
        ItemPricer.Price p = pricer.price(n, true, tax, false);
        if (p.known()) return p.each();
        double bin = LowestBinPrices.SHARED.price(ItemPricer.idFor(n));
        return bin > 0 ? bin : pricer.price(n, true, 0, true).each();
    }
}
