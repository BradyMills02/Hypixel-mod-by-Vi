package vi.modid.diana;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.mining.BazaarPrices;
import vi.modid.skyblock.LowestBinPrices;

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
import java.util.function.Predicate;

/**
 * Values Diana loot. For each item, in order:
 *  1. NPC sell price, if you switched that drop to NPC pricing (a toggle in the settings, or "npc" in the
 *     price file). NPC prices come from Hypixel's item list, with built-in fallbacks.
 *  2. Your own price from config/skyhub_diana_prices.json (name -> coins each).
 *  3. Live Bazaar price.
 *  4. Lowest Buy It Now price on the Auction House, if that setting is on (Manti-core, Shimmering Wool...).
 * Anything left over shows as n/a and isn't counted.
 */
public final class DianaPrices {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public enum Source { NPC, MANUAL, BAZAAR, AUCTION, NONE }

    public record Price(double each, Source source) {
        static final Price NONE = new Price(-1, Source.NONE);
        public boolean known() { return source != Source.NONE; }
    }

    /** Display name (normalised) -> Bazaar product id, where the item list can't tell us. */
    private static final Map<String, String> IDS = Map.of(
            "chimera i", "ENCHANTMENT_ULTIMATE_CHIMERA_1",
            "chimera", "ENCHANTMENT_ULTIMATE_CHIMERA_1",
            // Hypixel moved Looting VII to a new id, the old one has no orders
            "looting vii", "ENCHANTMENT_LOOTING_NEW_7");

    /** NPC sell prices from the Mythological Ritual v2 patch notes, used until the live item list loads. */
    private static final Map<String, Double> NPC_FALLBACK = Map.of(
            "enchanted ancient claw", 32_000.0,
            "crochet tiger plushie", 250_000.0,
            "antique remedies", 250_000.0,
            "dwarf turtle shelmet", 250_000.0,
            "washedup souvenir", 250_000.0,
            "daedalus stick", 1_000_000.0,
            "minos relic", 5_000_000.0);

    private static final java.util.regex.Pattern ENCHANT = java.util.regex.Pattern.compile("^(.+?) ([IVX]+)$");

    private static final java.util.regex.Pattern NUMBERED = java.util.regex.Pattern.compile("^(.+?) (10|[1-9])$");
    private static final String[] ROMAN = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};

    /** Drops worth showing even without a price, so they can't end up hidden under "+N more". */
    private static final Set<String> RARE_DROPS = Set.of("manticore", "fateful stinger", "chimera i", "chimera", "brain food",
            "shimmering wool", "daedalus stick", "minos relic", "crown of greed", "braided griffin feather", "looting vii");

    /** Name to look prices up by: book wrapper removed, and "Chimera 1" (as chat writes it) as "Chimera I". */
    String lookupName(String name) {
        name = DianaChat.unwrapBook(name).trim();
        java.util.regex.Matcher m = NUMBERED.matcher(name);
        return m.matches() && items.find(name) == null
                ? m.group(1) + " " + ROMAN[Integer.parseInt(m.group(2)) - 1] : name;
    }

    public boolean isRareDrop(String name) { return RARE_DROPS.contains(DianaChat.norm(lookupName(name))); }

    private static int roman(String r) {
        int total = 0, prev = 0;
        for (int i = r.length() - 1; i >= 0; i--) {
            int v = switch (r.charAt(i)) { case 'I' -> 1; case 'V' -> 5; case 'X' -> 10; default -> 0; };
            total += v < prev ? -v : v;
            prev = Math.max(prev, v);
        }
        return total;
    }

    private final BazaarPrices bazaar = new BazaarPrices();
    private final SkyBlockItems items = new SkyBlockItems();
    private final Map<String, Double> manual = new HashMap<>();
    private final Set<String> manualNpc = new HashSet<>();
    private Path file;

    public void init(Path configDir) {
        file = configDir.resolve("skyhub_diana_prices.json");
        try {
            if (!Files.exists(file)) {
                Map<String, Object> defaults = new LinkedHashMap<>();
                defaults.put("_help", "Item name -> coins each, or \"npc\" to use its NPC sell price. 0 = ignore.");
                defaults.put("Crown of Greed", 0);
                defaults.put("Shimmering Wool", 0);
                defaults.put("Cretan Urn", 0);
                try (Writer w = Files.newBufferedWriter(file)) { GSON.toJson(defaults, w); }
            }
            reload();
        } catch (Exception e) {
            LOGGER.warn("Could not set up {}", file, e);
        }
    }

    /** Re-reads the manual price file. */
    public void reload() {
        manual.clear();
        manualNpc.clear();
        if (file == null || !Files.exists(file)) return;
        try (Reader r = Files.newBufferedReader(file)) {
            JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
            for (var e : o.entrySet()) {
                if (e.getKey().startsWith("_")) continue;
                JsonElement v = e.getValue();
                String key = DianaChat.norm(e.getKey());
                if (v.isJsonPrimitive() && v.getAsJsonPrimitive().isString()) {
                    if ("npc".equalsIgnoreCase(v.getAsString().trim())) manualNpc.add(key);
                } else if (v.getAsDouble() > 0) {
                    manual.put(key, v.getAsDouble());
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Bad {}, ignoring manual prices", file, e);
        }
    }

    public void tick() { bazaar.tick(); items.tick(); }
    public void refreshNow() { bazaar.refreshNow(); LowestBinPrices.SHARED.refreshNow(); items.refreshNow(); reload(); }
    public boolean loaded() { return bazaar.isLoaded(); }
    public String status() { return bazaar.status(); }

    public String bazaarId(String name) {
        name = lookupName(name);
        String n = DianaChat.norm(name);
        String id = IDS.get(n);
        if (id != null) return id;
        // any enchanted book, e.g. "Chimera I": try the ultimate-enchant id, then the normal one
        java.util.regex.Matcher ench = ENCHANT.matcher(name.trim());
        if (ench.matches()) {
            String base = ench.group(1).toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_");
            int lvl = roman(ench.group(2));
            for (String cand : new String[]{"ENCHANTMENT_ULTIMATE_" + base + "_" + lvl, "ENCHANTMENT_" + base + "_" + lvl}) {
                if (bazaar.hasPrice(cand, false) || bazaar.hasPrice(cand, true)) return cand;
            }
        }
        SkyBlockItems.Info info = items.find(name);
        if (info == null && n.endsWith(" shard")) return "SHARD_" + n.substring(0, n.length() - 6).toUpperCase(Locale.ROOT).replace(' ', '_');
        return info != null ? info.id() : n.toUpperCase(Locale.ROOT).replace(' ', '_');
    }

    /** Rarities for Diana drops, used until the live item list loads (or if it has no tier). */
    private static final Map<String, String> TIER_FALLBACK = Map.ofEntries(
            Map.entry("chimera i", "MYTHIC"), Map.entry("chimera", "MYTHIC"), Map.entry("looting vii", "EPIC"),
            Map.entry("griffin feather", "RARE"), Map.entry("mythos fragment", "EPIC"),
            Map.entry("ancient claw", "RARE"), Map.entry("enchanted ancient claw", "EPIC"),
            Map.entry("enchanted gold", "UNCOMMON"), Map.entry("enchanted gold block", "RARE"),
            Map.entry("daedalus stick", "LEGENDARY"), Map.entry("minos relic", "EPIC"),
            Map.entry("crown of greed", "LEGENDARY"), Map.entry("shimmering wool", "LEGENDARY"),
            Map.entry("dwarf turtle shelmet", "RARE"), Map.entry("antique remedies", "EPIC"),
            Map.entry("crochet tiger plushie", "EPIC"), Map.entry("washedup souvenir", "LEGENDARY"),
            Map.entry("cretan urn", "LEGENDARY"), Map.entry("hilt of revelations", "LEGENDARY"),
            Map.entry("brain food", "LEGENDARY"), Map.entry("manticore", "MYTHIC"));

    /** SkyBlock rarity name (COMMON...DIVINE) for an item, COMMON if unknown. */
    public String tier(String name) {
        name = lookupName(name);
        SkyBlockItems.Info info = items.find(name);
        if (info != null && info.tier() != null) return info.tier();
        return TIER_FALLBACK.getOrDefault(DianaChat.norm(name), "COMMON");
    }

    /** NPC sell price per item, or -1 if unknown. */
    public double npcPrice(String name) {
        SkyBlockItems.Info info = items.find(name);
        if (info != null && info.npcPrice() > 0) return info.npcPrice();
        return NPC_FALLBACK.getOrDefault(DianaChat.norm(name), -1.0);
    }

    /**
     * @param npcToggle true for items the player switched to NPC pricing in the settings.
     * @param auction   use the lowest Buy It Now price for items the Bazaar doesn't sell.
     */
    public Price price(String name, Predicate<String> npcToggle, boolean sellOffer, double taxFraction, boolean auction) {
        name = lookupName(name);
        String key = DianaChat.norm(name);
        if (npcToggle.test(key) || manualNpc.contains(key)) {
            double npc = npcPrice(name);
            if (npc > 0) return new Price(npc, Source.NPC); // NPC sales have no tax
        }
        Double m = manual.get(key);
        if (m != null) return new Price(m, Source.MANUAL);
        String id = bazaarId(name);
        if (bazaar.hasPrice(id, sellOffer)) return new Price(bazaar.price(id, sellOffer) * (1 - taxFraction), Source.BAZAAR);
        double bin = auction ? LowestBinPrices.SHARED.price(id) : 0;
        return bin > 0 ? new Price(bin, Source.AUCTION) : Price.NONE;
    }
}
