package vi.modid.client;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import vi.modid.alerts.Alerts;
import vi.modid.fishing.FishingChat;
import vi.modid.fishing.SeaCreatureAlertFeature;
import vi.modid.fishing.SeaCreatureData;
import vi.modid.skyblock.Text;

import java.util.HashMap;
import java.util.Map;

/** Listens for sea creature catch lines and raises an alert for the ones you care about. */
public final class SeaCreatureAlertClient {
    private static SeaCreatureAlertFeature feature;
    /** Sea creatures caught since the last alert for each creature name (this game session). */
    private static final Map<String, Integer> sinceLast = new HashMap<>();
    private static int catches;

    private SeaCreatureAlertClient() {}

    public static void register(SeaCreatureAlertFeature f) {
        feature = f;
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay || !feature.isEnabled()) return;
            onLine(Text.strip(message.getString()));
        });
    }

    private static void onLine(String plain) {
        FishingChat.Event e = FishingChat.parse(plain);
        if (e == null) return;
        if (e.kind() == FishingChat.Kind.DOUBLE_HOOK) {
            if (feature.debug.get()) SkyHubClient.LOGGER.info("[sea creature alert] double hook: '{}'", plain);
            if (feature.doubleHook.get()) {
                if (feature.screen.get()) Alerts.show("Double Hook!", 0xFF55FFFF, false);
                if (feature.sound.get()) Alerts.ding(1.6f);
            }
            return;
        }
        if (e.kind() != FishingChat.Kind.SEA_CREATURE || e.creature() == null) return;
        SeaCreatureData.SeaCreature sc = e.creature();
        catches++;
        for (String k : sinceLast.keySet()) sinceLast.merge(k, 1, Integer::sum);
        if (!wanted(sc)) return;

        int took = sinceLast.getOrDefault(sc.name(), catches);
        sinceLast.put(sc.name(), 0);
        if (feature.debug.get()) SkyHubClient.LOGGER.info("[sea creature alert] '{}' -> {} ({}, rare={})", plain, sc.name(), sc.rarity(), sc.rare());
        int color = Text.rarityColor(sc.rarity());
        if (feature.screen.get()) Alerts.show(sc.name() + "!", color, false);
        if (feature.sound.get()) Alerts.ding(sc.rare() ? 0.7f : 1.2f);
        if (feature.chat.get()) Chat.say("§e" + sc.name() + "§r after §b" + took + "§r sea creature" + (took == 1 ? "" : "s")
                + " (this game session).");
    }

    private static boolean wanted(SeaCreatureData.SeaCreature sc) {
        int rank = Text.rarityRank(sc.rarity());
        return switch (feature.which.get()) {
            case "Every Creature" -> true;
            case "Epic+" -> sc.rare() || rank >= Text.rarityRank("EPIC");
            case "Legendary+" -> sc.rare() || rank >= Text.rarityRank("LEGENDARY");
            default -> sc.rare();
        };
    }
}
