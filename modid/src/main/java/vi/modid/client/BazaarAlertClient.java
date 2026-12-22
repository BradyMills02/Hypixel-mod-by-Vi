package vi.modid.client;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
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
import java.util.List;

/** Keeps the shared Bazaar prices fresh while there is something to watch and checks alerts on each new fetch. */
public final class BazaarAlertClient {
    private static BazaarAlertFeature feature;
    private static long checked;
    private static long reminded; // 0 after a restart, so a still firing alert shows up straight away
    private static boolean dirty = true;

    private BazaarAlertClient() {}

    public static void register(BazaarAlertFeature f, Path configDir) {
        feature = f;
        AlertStore.init(configDir);
        vi.modid.bazaar.SeenItems.register(configDir);
        ClientTickEvents.END_CLIENT_TICK.register(BazaarAlertClient::tick);
        // Run by the [Dismiss] chat button. A client command, so it never reaches the server.
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommands.literal("lodestone").then(ClientCommands.literal("alerts")
                        .then(ClientCommands.literal("dismiss")
                                .then(ClientCommands.argument("id", StringArgumentType.word()).executes(ctx -> {
                                    dismiss(StringArgumentType.getString(ctx, "id"));
                                    return 1;
                                }))))));
    }

    public static void dismiss(String key) {
        PriceAlert a = AlertStore.dismiss(key);
        Chat.say(a == null ? "§7That price alert is not firing."
                : "§7Dismissed " + BazaarItems.name(a.id) + ". It will fire again the next time the price gets there.");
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
        if (mc.player == null || !bz.isLoaded()) return;
        boolean newFire = false;
        if (dirty || bz.lastOk() != checked) {
            checked = bz.lastOk();
            dirty = false;
            newFire = check(bz);
        }
        remind(bz, newFire);
    }

    /** Updates every alert from the latest prices. True if one started firing. */
    private static boolean check(BazaarPrices bz) {
        boolean newFire = false;
        boolean changed = false;
        for (PriceAlert a : AlertStore.alerts()) {
            double price = bz.price(a.id, a.instantBuy);
            boolean wasArmed = a.armed, wasFiring = a.firing;
            boolean fire = AlertLogic.step(a, price);
            newFire |= fire;
            changed |= wasArmed != a.armed || wasFiring != a.firing;
            if (feature.debug.get()) {
                SkyHubClient.LOGGER.info("[bazaar alerts] {} {} price={} enabled={} armed {}->{} firing {}->{}",
                        a.id, a.condition(), price, a.enabled, wasArmed, a.armed, wasFiring, a.firing);
            }
        }
        if (changed) AlertStore.save();
        return newFire;
    }

    /** One chat line per firing alert and a single ding, at once for a new alert and then every interval. */
    private static void remind(BazaarPrices bz, boolean newFire) {
        List<PriceAlert> firing = AlertStore.alerts().stream().filter(a -> a.enabled && a.firing).toList();
        long now = System.currentTimeMillis();
        long every = Math.round(feature.remindEvery.get() * 1000);
        if (!AlertLogic.remindNow(newFire, !firing.isEmpty(), now, reminded, every)) return;
        reminded = now;
        String first = null;
        for (PriceAlert a : firing) {
            String name = BazaarItems.name(a.id);
            String price = (a.instantBuy ? "instant-buy " : "instant-sell ")
                    + AlertLogic.formatPrice(bz.price(a.id, a.instantBuy));
            if (first == null) first = name + ": " + price;
            Component button = Component.literal("§c§l[Dismiss]").withStyle(s -> s
                    .withClickEvent(new ClickEvent.RunCommand("/lodestone alerts dismiss " + a.key))
                    .withHoverEvent(new HoverEvent.ShowText(Component.literal("Stop reminding me about this"))));
            Chat.say(Component.literal("§ePrice alert: §f" + name + " " + price + " coins ("
                    + (a.above ? "at or above " : "at or below ") + AlertLogic.formatPrice(a.target) + ") ")
                    .append(button));
        }
        if (newFire) {
            String big = first + (firing.size() > 1 ? " (+" + (firing.size() - 1) + " more, see chat)" : "");
            Alerts.show(big, 0xFFFFD54F, feature.sound.get());
        } else if (feature.sound.get()) {
            Alerts.ding(1.0f);
        }
    }
}
