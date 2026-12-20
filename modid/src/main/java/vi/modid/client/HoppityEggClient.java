package vi.modid.client;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import vi.modid.alerts.Alerts;
import vi.modid.chocolate.HoppityEggFeature;
import vi.modid.skyblock.Text;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** "HOPPITY'S HUNT A Chocolate Breakfast Egg has appeared!" (from memory; debug logs every Hoppity line). */
public final class HoppityEggClient {
    private static final Pattern APPEARED = Pattern.compile("(?i)^HOPPITY'S HUNT (?:A|An) Chocolate (.+?) Egg has appeared!?$");

    private HoppityEggClient() {}

    public static void register(HoppityEggFeature f) {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay || !f.isEnabled()) return;
            String s = Text.strip(message.getString());
            if (!s.toUpperCase().contains("HOPPITY")) return;
            if (f.debug.get()) SkyHubClient.LOGGER.info("[hoppity egg] '{}'", s);
            Matcher m = APPEARED.matcher(s);
            if (!m.matches()) return;
            if (f.screen.get()) Alerts.show(m.group(1) + " Egg appeared!", 0xFFFFAA00, false);
            if (f.sound.get()) Alerts.ding(1.4f);
        });
    }
}
