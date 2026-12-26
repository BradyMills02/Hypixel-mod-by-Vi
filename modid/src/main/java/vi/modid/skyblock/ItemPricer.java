package vi.modid.skyblock;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.client.HuntingClient;
import vi.modid.diana.SkyBlockItems;
import vi.modid.mining.BazaarPrices;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prices items by display name for a tracker. For each item, in order:
 *  1. your own price in this tracker's file (config/skyhub_&lt;name&gt;_prices.json): coins each, or "npc";
 *  2. the live Bazaar price (shared Bazaar fetcher);
 *  3. the NPC sell price, if "use NPC price when not on the Bazaar" is on.
 * Anything else shows as n/a and isn't counted.
 */
public final class ItemPricer {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Pattern ENCHANT = Pattern.compile("^(.+?) ([IVX]+)$");
    private static final Pattern BOOK = Pattern.compile("^Enchanted Book\\s*\\((.+)\\)$", Pattern.CASE_INSENSITIVE);

    /** Enchants shown in game under another name than their id: shown name -> id (without "ultimate_"). */
    public static final Map<String, String> RENAMED_ENCHANTS = Map.ofEntries(
            Map.entry("Duplex", "reiterate"), Map.entry("Turbo-Cacti", "turbo_cactus"), Map.entry("Turbo-Cocoa", "turbo_coco"),
            Map.entry("Prismatic", "pristine"), Map.entry("Dragon Tracer", "aiming"), Map.entry("Drain", "syphon"),
            Map.entry("Gravity", "dragon_hunter"), Map.entry("Woodsplitter", "arcane"), Map.entry("Pyroclasm", "magmarizer"),
            Map.entry("Vivacious Vitality", "ferocious_mana"), Map.entry("Hardened Vitality", "hardened_mana"),
            Map.entry("Strong Vitality", "strong_mana"), Map.entry("Vampiric Vitality", "mana_vampire"));

    public enum Source { MANUAL, BAZAAR, NPC, NONE }

    public record Price(double each, Source source) {
        public static final Price NONE = new Price(0, Source.NONE);
        public boolean known() { return source != Source.NONE; }
    }

    private final Map<String, Double> manual = new HashMap<>();
    private final Set<String> manualNpc = new HashSet<>();
    private Path file;

    public static BazaarPrices bazaar() { return HuntingClient.BAZAAR; }
    public static SkyBlockItems items() { return SkyBlockItems.SHARED; }

    /** Keeps the shared price sources fresh; safe to call every tick from several features. */
    public static void tickShared() { bazaar().tick(); items().tick(); }

    public void init(Path configDir, String fileName, Map<String, Object> defaults) {
        file = configDir.resolve(fileName);
        try {
            if (!Files.exists(file)) {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("_help", "Item name -> coins each, or \"npc\" to use its NPC sell price. 0 = worth nothing.");
                d.putAll(defaults);
                try (Writer w = Files.newBufferedWriter(file)) { GSON.toJson(d, w); }
            }
        } catch (Exception e) {
            LOGGER.warn("Could not create {}", file, e);
        }
        reload();
    }

    public void reload() {
        manual.clear();
        manualNpc.clear();
        if (file == null || !Files.exists(file)) return;
        try (Reader r = Files.newBufferedReader(file)) {
            JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
            for (var e : o.entrySet()) {
                if (e.getKey().startsWith("_")) continue;
                JsonElement v = e.getValue();
                String key = Text.norm(e.getKey());
                if (v.isJsonPrimitive() && v.getAsJsonPrimitive().isString()) {
                    if ("npc".equalsIgnoreCase(v.getAsString().trim())) manualNpc.add(key);
                } else {
                    manual.put(key, Math.max(0, v.getAsDouble()));
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Bad {}, ignoring manual prices", file, e);
        }
    }

    public void refreshNow() { bazaar().refreshNow(); items().refreshNow(); reload(); }

    /** Bazaar product id for a display name (enchanted books get their ENCHANTMENT_ id). */
    public static String idFor(String name) {
        String n = name.trim();
        Matcher b = BOOK.matcher(n);
        if (b.matches()) n = b.group(1).trim();
        Matcher ench = ENCHANT.matcher(n);
        if (ench.matches()) {
            String shown = ench.group(1);
            for (var e : RENAMED_ENCHANTS.entrySet()) if (e.getKey().equalsIgnoreCase(shown)) shown = e.getValue();
            String base = shown.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_");
            int lvl = roman(ench.group(2));
            for (String cand : new String[]{"ENCHANTMENT_ULTIMATE_" + base + "_" + lvl, "ENCHANTMENT_" + base + "_" + lvl}) {
                if (bazaar().hasPrice(cand, false) || bazaar().hasPrice(cand, true)) return cand;
            }
        }
        SkyBlockItems.Info info = items().find(n);
        return info != null ? info.id() : Text.norm(n).toUpperCase(Locale.ROOT).replace(' ', '_');
    }

    /** SkyBlock rarity of an item ("COMMON" if unknown). */
    public static String tier(String name) {
        SkyBlockItems.Info info = items().find(name);
        return info != null && info.tier() != null ? info.tier() : "COMMON";
    }

    public Price price(String name, boolean sellOffer, double taxFraction, boolean npcFallback) {
        String key = Text.norm(name);
        Double m = manual.get(key);
        if (m != null) return new Price(m, Source.MANUAL);
        if (manualNpc.contains(key)) {
            double npc = npc(name);
            if (npc > 0) return new Price(npc, Source.NPC);
        }
        String id = idFor(name);
        if (bazaar().hasPrice(id, sellOffer)) return new Price(bazaar().price(id, sellOffer) * (1 - taxFraction), Source.BAZAAR);
        if (npcFallback) {
            double npc = npc(name);
            if (npc > 0) return new Price(npc, Source.NPC);
        }
        return Price.NONE;
    }

    private static double npc(String name) {
        SkyBlockItems.Info info = items().find(name);
        return info != null ? info.npcPrice() : 0;
    }

    public static boolean pricesLoaded() { return bazaar().isLoaded(); }
    public static String priceStatus() { return bazaar().status(); }

    private static int roman(String r) {
        int total = 0, prev = 0;
        for (int i = r.length() - 1; i >= 0; i--) {
            int v = switch (r.charAt(i)) { case 'I' -> 1; case 'V' -> 5; case 'X' -> 10; default -> 0; };
            total += v < prev ? -v : v;
            prev = Math.max(prev, v);
        }
        return total;
    }
}
