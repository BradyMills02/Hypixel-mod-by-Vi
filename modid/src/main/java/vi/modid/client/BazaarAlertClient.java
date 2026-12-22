package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import vi.modid.alerts.Alerts;
import vi.modid.bazaar.AlertLogic;
import vi.modid.bazaar.AlertStore;
import vi.modid.bazaar.BazaarAlertFeature;
import vi.modid.bazaar.BazaarItems;
import vi.modid.bazaar.PriceAlert;
import vi.modid.client.gui.BazaarAlertsScreen;
import vi.modid.client.gui.BazaarPickerScreen;
import vi.modid.mining.BazaarPrices;
import vi.modid.skyblock.ItemPricer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Keeps the shared Bazaar prices fresh while there is something to watch and checks alerts on each new fetch. */
public final class BazaarAlertClient {
    private static BazaarAlertFeature feature;
    private static long checked;
    private static boolean dirty = true;

    private BazaarAlertClient() {}

    public static void register(BazaarAlertFeature f, Path configDir) {
        feature = f;
        AlertStore.init(configDir);
        vi.modid.bazaar.SeenItems.register(configDir);
        ClientTickEvents.END_CLIENT_TICK.register(BazaarAlertClient::tick);
    }

    public static BazaarAlertFeature feature() { return feature; }

    /** Check again on the next tick, without waiting for a new price fetch. */
    public static void checkSoon() { dirty = true; }

    public static void openPicker() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreenAndShow(new BazaarPickerScreen(mc.gui.screen()));
    }

    public static void openList() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreenAndShow(new BazaarAlertsScreen(mc.gui.screen()));
    }

    private static void tick(Minecraft mc) {
        if (!feature.isEnabled() || !AlertStore.anyEnabled()) return;
        ItemPricer.tickShared();
        BazaarPrices bz = ItemPricer.bazaar();
        // only fire where the chat line can be seen, so nothing is used up on the title screen
        if (mc.player == null || !bz.isLoaded() || (!dirty && bz.lastOk() == checked)) return;
        checked = bz.lastOk();
        dirty = false;
        check(bz);
    }

    private static void check(BazaarPrices bz) {
        List<String> fired = new ArrayList<>();
        boolean changed = false;
        for (PriceAlert a : AlertStore.alerts()) {
            double price = bz.price(a.id, a.instantBuy);
            boolean wasArmed = a.armed;
            boolean fire = AlertLogic.step(a, price);
            changed |= wasArmed != a.armed;
            if (feature.debug.get()) {
                SkyHubClient.LOGGER.info("[bazaar alerts] {} {} price={} enabled={} armed {}->{} fire={}",
                        a.id, a.condition(), price, a.enabled, wasArmed, a.armed, fire);
            }
            if (!fire) continue;
            String name = BazaarItems.name(a.id);
            String now = (a.instantBuy ? "instant-buy" : "instant-sell") + " " + AlertLogic.formatPrice(price);
            fired.add(name + ": " + now);
            Chat.say("§ePrice alert: §f" + name + " " + now + " coins (" + (a.above ? "at or above " : "at or below ")
                    + AlertLogic.formatPrice(a.target) + ")");
        }
        if (changed) AlertStore.save();
        if (!fired.isEmpty()) {
            String big = fired.get(0) + (fired.size() > 1 ? " (+" + (fired.size() - 1) + " more, see chat)" : "");
            Alerts.show(big, 0xFFFFD54F, feature.sound.get());
        }
    }
}
