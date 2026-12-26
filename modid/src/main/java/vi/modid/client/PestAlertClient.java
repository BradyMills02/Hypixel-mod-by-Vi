package vi.modid.client;

import vi.modid.alerts.Alerts;
import vi.modid.farming.PestAlertFeature;
import vi.modid.skyblock.Text;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pest spawn lines look like "GROSS! A Pest has appeared in Plot - 5!" or "EWW! 2 Pests have spawned in Plot - 12!"
 * (from memory; the debug toggle logs every line that mentions a pest so the pattern can be fixed).
 * Pests that spawned while you were away: "GROSS! While you were offline, Pests spawned in Plots 12, 9 and 3!"
 */
public final class PestAlertClient {
    static final Pattern SPAWN = Pattern.compile("(?i)^.*?(?:(\\d+) |an? )?\\W*Pests? ha(?:s|ve) (?:appeared|spawned) in (?:the )?(?:Plot\\s*-?\\s*)?(.+?)!?$");
    private static final Pattern OFFLINE = Pattern.compile("(?i)^\\w+! While you were offline, \\W*(Pests?) spawned in (Plots? .+?)!?$");

    private PestAlertClient() {}

    public static void register(PestAlertFeature f) {
        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (overlay || !f.isEnabled()) return;
            String s = Text.strip(message.getString());
            if (!s.toLowerCase().contains("pest")) return;
            if (f.debug.get()) SkyHubClient.LOGGER.info("[pest alert] '{}'", s);
            if (s.contains(":")) return; // player chat
            String what = what(s);
            if (what == null) return;
            if (f.screen.get() && !PestSwapClient.willPopUp()) Alerts.show(what + "!", 0xFF8BC34A, false);
            if (f.sound.get()) Alerts.ding(0.8f);
        });
    }

    /** "Pest in Plot 5" or "3 pests in The Barn", from a spawn line, or null if it is not one. */
    static String what(String line) {
        Matcher m = OFFLINE.matcher(line);
        if (m.matches()) return m.group(1) + " in " + m.group(2);
        m = SPAWN.matcher(line);
        if (!m.matches()) return null;
        String plot = m.group(2).trim();
        return (m.group(1) == null ? "Pest" : m.group(1) + " pests") + " in " + (plot.equals("Barn") ? "The Barn" : "Plot " + plot);
    }
}
