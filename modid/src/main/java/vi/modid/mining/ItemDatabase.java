package vi.modid.mining;

import com.google.gson.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Knows how items compact into each other. Each "chain" is an ordered list of tiers from raw
 * to most compacted (sack-safe) form. amount = how many RAW units one of that tier is worth.
 * Gemstones are generated in code (Rough > Flawed > Fine > Flawless, 80x each step).
 * Everything else comes from mining_items.json, which is copied to config/skyhub_mining_items.json
 * on first run so you can fix a ratio or add an item without recompiling.
 */
public final class ItemDatabase {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final String RESOURCE = "/assets/modbyvi/mining_items.json";
    private static final String[] GEMS = {"Ruby", "Amber", "Sapphire", "Jade", "Amethyst", "Topaz",
            "Jasper", "Opal", "Onyx", "Aquamarine", "Citrine", "Peridot"};

    public record Tier(String name, String id, long amount) {}

    public static final class Chain {
        public final String key;
        public final List<Tier> tiers = new ArrayList<>(); // ascending: raw first
        Chain(String key) { this.key = key; }
    }

    public record Match(Chain chain, Tier tier) {}

    private final Map<String, Match> byName = new HashMap<>();

    public ItemDatabase() { addGems(); }

    private void addGems() {
        for (String g : GEMS) {
            Chain c = new Chain(g + " Gemstone");
            String up = g.toUpperCase(Locale.ROOT);
            c.tiers.add(new Tier("Rough " + g + " Gemstone", "ROUGH_" + up + "_GEM", 1));
            c.tiers.add(new Tier("Flawed " + g + " Gemstone", "FLAWED_" + up + "_GEM", 80));
            c.tiers.add(new Tier("Fine " + g + " Gemstone", "FINE_" + up + "_GEM", 6_400));
            c.tiers.add(new Tier("Flawless " + g + " Gemstone", "FLAWLESS_" + up + "_GEM", 512_000));
            register(c);
        }
    }

    public void loadDefaults(Path configDir) {
        Path target = configDir.resolve("skyhub_mining_items.json");
        try {
            if (!Files.exists(target)) {
                try (InputStream in = ItemDatabase.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) Files.copy(in, target);
                }
            }
            try (Reader r = Files.newBufferedReader(target)) { load(r); return; }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not read {} , using built-in item list", target, e);
        }
        try (InputStream in = ItemDatabase.class.getResourceAsStream(RESOURCE);
             Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            load(r);
        } catch (IOException | RuntimeException e) {
            LOGGER.error("Could not load built-in mining item list", e);
        }
    }

    public void load(Reader reader) {
        JsonArray arr = JsonParser.parseReader(reader).getAsJsonArray();
        for (JsonElement el : arr) {
            JsonObject o = el.getAsJsonObject();
            String name = o.get("name").getAsString();
            Chain c = new Chain(name);
            c.tiers.add(new Tier(name, o.get("id").getAsString(), 1));
            if (o.has("enchanted")) {
                JsonObject e = o.getAsJsonObject("enchanted");
                c.tiers.add(new Tier(e.get("name").getAsString(), e.get("id").getAsString(), e.get("ratio").getAsLong()));
            }
            register(c);
        }
    }

    private void register(Chain c) {
        for (Tier t : c.tiers) byName.put(norm(t.name()), new Match(c, t));
    }

    /** Finds the chain/tier for an item name as shown in chat. Unknown items get a guessed 1-tier chain. */
    public Match find(String displayName) {
        String n = norm(displayName);
        Match m = byName.get(n);
        if (m != null) return m;
        Chain c = new Chain(n);
        c.tiers.add(new Tier(displayName.trim(), n.toUpperCase(Locale.ROOT).replace(' ', '_'), 1));
        register(c);
        return byName.get(n);
    }

    /** Lowercase, drops gem symbols/colour junk, collapses spaces. */
    static String norm(String s) {
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) {
            if (Character.isLetterOrDigit(ch) || ch == ' ') b.append(Character.toLowerCase(ch));
        }
        return b.toString().trim().replaceAll("\\s+", " ");
    }
}
