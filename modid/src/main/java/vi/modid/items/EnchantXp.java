package vi.modid.items;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * XP levels it costs to apply each enchantment tier, plus vanilla level-to-XP maths.
 * Data: enchants_xp_cost from NotEnoughUpdates-REPO (MIT, see assets/modbyvi/data/ENCHANTS_NEU_REPO_LICENSE.txt).
 */
public final class EnchantXp {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final String RESOURCE = "/assets/modbyvi/data/enchants_xp_cost.json";
    private static Map<String, int[]> costs;

    private EnchantXp() {}

    /** Levels to apply this enchant at this tier (e.g. "sharpness", 6), or -1 if unknown. */
    public static int levels(String enchant, int tier) {
        int[] c = table().get(enchant);
        if (c == null || tier < 1 || tier > c.length) return -1;
        return c[tier - 1];
    }

    /** Total XP points needed to go from level 0 to this level (Minecraft 1.8+ values, which SkyBlock uses). */
    public static long pointsForLevel(int level) {
        long l = Math.max(0, level);
        if (l <= 16) return l * l + 6 * l;
        if (l <= 31) return Math.round(2.5 * l * l - 40.5 * l + 360);
        return Math.round(4.5 * l * l - 162.5 * l + 2220);
    }

    private static synchronized Map<String, int[]> table() {
        if (costs != null) return costs;
        Map<String, int[]> m = new HashMap<>();
        try (InputStream in = EnchantXp.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException("missing " + RESOURCE);
            JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var e : o.entrySet()) {
                if (e.getKey().startsWith("_") || !e.getValue().isJsonArray()) continue;
                JsonArray a = e.getValue().getAsJsonArray();
                int[] c = new int[a.size()];
                for (int i = 0; i < c.length; i++) c[i] = a.get(i).getAsInt();
                m.put(e.getKey(), c);
            }
        } catch (Exception ex) {
            LOGGER.warn("Could not load enchant XP costs", ex);
        }
        costs = m;
        return m;
    }
}
