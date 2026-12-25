package vi.modid.hunting;

import vi.modid.core.SafeFiles;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Every attribute shard, its fusion recipes and default hunting rates.
 *
 * Data comes from SkyShards (github.com/Campionnn/skyshards, MIT licence): a copy ships inside the mod and a
 * fresh copy is downloaded from GitHub at most once a day into config/skyhub_hunting/. Attribute names
 * (e.g. "Hitman Cooldown") come from the NotEnoughUpdates repo.
 *
 * Your own hunting rates can go in config/skyhub_hunting/my_rates.json ("Shard name" or id -> shards per hour).
 */
public final class ShardData {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final String RAW = "https://raw.githubusercontent.com/Campionnn/skyshards/master/public/";
    private static final long REFRESH_MS = 24L * 60 * 60 * 1000;

    /** One attribute shard. {@code rate} is shards per hour when hunted directly (0 = can't be hunted, fusion only). */
    public static final class Shard {
        public final int index;
        public final String id;          // e.g. "C22"
        public final String name;        // e.g. "Rabbit Mafioso"
        public final String ability;     // e.g. "Hitman Cooldown" (may be empty)
        public final String bazaarId;    // e.g. "SHARD_RABBIT_MAFIOSO"
        public final ShardRarity rarity;
        public final String family;
        public final String skill;       // "Global", "Combat", ...
        public final int fuseAmount;     // shards of this one used per fusion
        public final double defaultRate;
        double rate;
        /** Indexes into {@link #recipes()} of recipes that make this shard. */
        int[] madeBy = new int[0];

        Shard(int index, String id, String name, String ability, String bazaarId, ShardRarity rarity,
              String family, String skill, int fuseAmount, double rate) {
            this.index = index; this.id = id; this.name = name; this.ability = ability; this.bazaarId = bazaarId;
            this.rarity = rarity; this.family = family; this.skill = skill; this.fuseAmount = fuseAmount;
            this.defaultRate = rate; this.rate = rate;
        }

        public double rate() { return rate; }
        public boolean huntable() { return rate > 0; }
        public boolean fusionOnly() { return rate <= 0 && madeBy.length > 0; }
        public int[] madeBy() { return madeBy; }
        public String fullName() { return name + " Shard"; }
    }

    /** One fusion: fuse {@code a.fuseAmount} of a with {@code b.fuseAmount} of b to get {@code output} x {@code quantity}. */
    public record Recipe(int output, int quantity, int a, int b) {}

    // ------------------------------------------------------------------ current data

    private static volatile ShardData current = new ShardData(List.of(), List.of(), "not loaded");
    private static volatile int version;
    private static Path dir;
    private static volatile boolean downloading;
    private static volatile String status = "Loading shard data...";

    public static ShardData get() { return current; }
    /** Bumps whenever the data or your rates change, so cached calculations know to redo. */
    public static int version() { return version; }
    public static String status() { return status; }

    private final List<Shard> shards;
    private final List<Recipe> recipes;
    private final Map<String, Shard> byId = new HashMap<>();
    private final Map<String, Shard> byName = new HashMap<>();
    private final Map<String, Shard> byAbility = new HashMap<>();
    private final Map<String, Shard> byBazaar = new HashMap<>();
    private final String source;

    private ShardData(List<Shard> shards, List<Recipe> recipes, String source) {
        this.shards = shards;
        this.recipes = recipes;
        this.source = source;
        for (Shard s : shards) {
            byId.put(s.id, s);
            byName.put(s.name.toLowerCase(Locale.ROOT), s);
            if (!s.ability.isEmpty()) byAbility.put(s.ability.toLowerCase(Locale.ROOT), s);
            byBazaar.put(s.bazaarId, s);
        }
    }

    public List<Shard> shards() { return shards; }
    public List<Recipe> recipes() { return recipes; }
    public Shard byId(String id) { return byId.get(id); }
    public Shard byBazaarId(String id) { return byBazaar.get(id); }
    public String source() { return source; }
    public boolean loaded() { return !shards.isEmpty(); }

    /** "Grove", "grove shard", "Grove Shards" -> Grove. */
    public Shard byName(String name) {
        String n = name.toLowerCase(Locale.ROOT).trim();
        if (n.endsWith(" shards")) n = n.substring(0, n.length() - 7);
        else if (n.endsWith(" shard")) n = n.substring(0, n.length() - 6);
        Shard s = byName.get(n);
        return s != null ? s : byId.get(name.trim().toUpperCase(Locale.ROOT));
    }

    public Shard byAbility(String ability) { return byAbility.get(ability.toLowerCase(Locale.ROOT).trim()); }

    /**
     * The shard whose "&lt;Name&gt; Shard" appears in {@code text} (longest name wins, so "Rabbit Cat Shard" beats
     * "Cat Shard"). Returns null when no shard is named.
     */
    public Shard findInText(String text) {
        if (text == null || !text.contains("Shard")) return null;
        String low = text.toLowerCase(Locale.ROOT);
        Shard best = null;
        for (Shard s : shards) {
            String needle = s.name.toLowerCase(Locale.ROOT) + " shard";
            int at = low.indexOf(needle);
            if (at < 0) continue;
            if (at > 0 && Character.isLetter(low.charAt(at - 1))) continue; // "Rabbit Cat Shard" isn't "Cat Shard"
            if (best == null || s.name.length() > best.name.length()) best = s;
        }
        return best;
    }

    // ------------------------------------------------------------------ loading

    /** Loads the cached (or bundled) data straight away and checks GitHub for a newer copy in the background. */
    public static void init(Path configDir) {
        dir = configDir.resolve("skyhub_hunting");
        try {
            Files.createDirectories(dir);
            Path mine = dir.resolve("my_rates.json");
            if (!Files.exists(mine)) {
                Files.writeString(mine, "{\n  \"_help\": \"Your own hunting rates override the defaults: \\\"Shard name\\\": shards per hour. "
                        + "Example: \\\"Grove\\\": 120. Then press Reload in Hunting > Shard Planner.\"\n}\n");
            }
        } catch (Exception e) {
            LOGGER.warn("Could not create {}", dir, e);
        }
        reload();
        refreshFromGitHub(false);
    }

    /** Re-reads the files (after a download or after you edit my_rates.json). */
    public static synchronized void reload() {
        try {
            Path fusion = dir == null ? null : dir.resolve("fusion-data.json");
            Path rates = dir == null ? null : dir.resolve("rates.json");
            JsonObject fusionJson, ratesJson;
            String source;
            if (fusion != null && rates != null && Files.exists(fusion) && Files.exists(rates)) {
                try {
                    try (Reader r = Files.newBufferedReader(fusion)) { fusionJson = JsonParser.parseReader(r).getAsJsonObject(); }
                    try (Reader r = Files.newBufferedReader(rates)) { ratesJson = JsonParser.parseReader(r).getAsJsonObject(); }
                    if (!fusionJson.has("recipes")) throw new IllegalStateException("no recipes in the file");
                } catch (Exception broken) {
                    // throw the damaged download away: the built-in copy is used now and a new one is fetched
                    LOGGER.warn("Downloaded shard data is damaged, using the built-in copy", broken);
                    Files.deleteIfExists(fusion);
                    Files.deleteIfExists(rates);
                    reload();
                    return;
                }
                source = "downloaded " + Files.getLastModifiedTime(fusion).toString().substring(0, 10);
            } else {
                try (Reader r = new InputStreamReader(new GZIPInputStream(resource("fusion-data.json.gz")), StandardCharsets.UTF_8)) {
                    fusionJson = JsonParser.parseReader(r).getAsJsonObject();
                }
                try (Reader r = new InputStreamReader(resource("rates.json"), StandardCharsets.UTF_8)) {
                    ratesJson = JsonParser.parseReader(r).getAsJsonObject();
                }
                source = "built-in copy";
            }
            JsonObject abilities;
            try (Reader r = new InputStreamReader(resource("abilities.json"), StandardCharsets.UTF_8)) {
                abilities = JsonParser.parseReader(r).getAsJsonObject();
            }
            ShardData d = build(fusionJson, ratesJson, abilities, source);
            d.applyMyRates();
            current = d;
            version++;
            status = d.shards.size() + " shards, " + d.recipes.size() + " fusions (" + source + ")";
            LOGGER.info("Shard data: {}", status);
        } catch (Exception e) {
            status = "Shard data failed to load: " + e.getMessage();
            LOGGER.warn("Could not load shard data", e);
        }
    }

    private static InputStream resource(String name) {
        InputStream in = ShardData.class.getResourceAsStream("/assets/modbyvi/hunting/" + name);
        if (in == null) throw new IllegalStateException("missing resource " + name);
        return in;
    }

    private static ShardData build(JsonObject fusionJson, JsonObject ratesJson, JsonObject abilities, String source) {
        JsonObject shardsJson = fusionJson.getAsJsonObject("shards");
        List<Shard> shards = new ArrayList<>();
        Map<String, Integer> index = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : shardsJson.entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            String id = e.getKey();
            String bazaar = str(o, "internal_id");
            String ability = abilities.has(bazaar) ? abilities.get(bazaar).getAsString() : "";
            double rate = ratesJson.has(id) ? ratesJson.get(id).getAsDouble() : 0;
            int fuse = o.has("fuse_amount") ? o.get("fuse_amount").getAsInt() : 2;
            Shard s = new Shard(shards.size(), id, str(o, "name"), ability, bazaar, ShardRarity.parse(str(o, "rarity")),
                    str(o, "family"), str(o, "type"), fuse, rate);
            index.put(id, s.index);
            shards.add(s);
        }

        List<Recipe> recipes = new ArrayList<>();
        List<List<Integer>> madeBy = new ArrayList<>();
        for (int i = 0; i < shards.size(); i++) madeBy.add(new ArrayList<>());
        JsonObject recipesJson = fusionJson.getAsJsonObject("recipes");
        for (Map.Entry<String, JsonElement> t : recipesJson.entrySet()) {
            Integer out = index.get(t.getKey());
            if (out == null) continue;
            for (Map.Entry<String, JsonElement> q : t.getValue().getAsJsonObject().entrySet()) {
                int qty = Integer.parseInt(q.getKey());
                for (JsonElement pair : q.getValue().getAsJsonArray()) {
                    JsonArray p = pair.getAsJsonArray();
                    Integer a = index.get(p.get(0).getAsString()), b = index.get(p.get(1).getAsString());
                    if (a == null || b == null) continue;
                    madeBy.get(out).add(recipes.size());
                    recipes.add(new Recipe(out, qty, a, b));
                }
            }
        }
        for (Shard s : shards) s.madeBy = madeBy.get(s.index).stream().mapToInt(Integer::intValue).toArray();
        return new ShardData(Collections.unmodifiableList(shards), Collections.unmodifiableList(recipes), source);
    }

    private void applyMyRates() {
        if (dir == null) return;
        Path mine = dir.resolve("my_rates.json");
        if (!Files.exists(mine)) return;
        try (Reader r = Files.newBufferedReader(mine)) {
            JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
            int n = 0;
            for (Map.Entry<String, JsonElement> e : o.entrySet()) {
                if (!e.getValue().isJsonPrimitive() || !e.getValue().getAsJsonPrimitive().isNumber()) continue;
                Shard s = byName(e.getKey());
                if (s == null) { LOGGER.warn("my_rates.json: no shard called '{}'", e.getKey()); continue; }
                s.rate = e.getValue().getAsDouble();
                n++;
            }
            if (n > 0) LOGGER.info("Applied {} of your own hunting rates", n);
        } catch (Exception e) {
            LOGGER.warn("Could not read {}", mine, e);
        }
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    // ------------------------------------------------------------------ download

    /** Downloads fusion-data.json and rates.json from the SkyShards GitHub repo (if the copy is over a day old, or force). */
    public static void refreshFromGitHub(boolean force) {
        if (dir == null || downloading) return;
        Path fusion = dir.resolve("fusion-data.json");
        try {
            if (!force && Files.exists(fusion)
                    && System.currentTimeMillis() - Files.getLastModifiedTime(fusion).toMillis() < REFRESH_MS) return;
        } catch (Exception ignored) {
        }
        downloading = true;
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        Thread t = new Thread(() -> {
            try {
                String f = fetch(http, RAW + "fusion-data.json");
                String r = fetch(http, RAW + "rates.json");
                JsonParser.parseString(f).getAsJsonObject().getAsJsonObject("recipes"); // sanity check before saving
                JsonParser.parseString(r).getAsJsonObject();
                SafeFiles.write(dir.resolve("rates.json"), r);
                SafeFiles.write(fusion, f);
                reload();
            } catch (Exception e) {
                LOGGER.warn("Shard data download failed, keeping {}", current.source, e);
            } finally {
                downloading = false;
            }
        }, "ModByVi-ShardData");
        t.setDaemon(true);
        t.start();
    }

    private static String fetch(HttpClient http, String url) throws Exception {
        HttpResponse<String> resp = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                .header("User-Agent", "ModByVi (Minecraft mod)").GET().build(), HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) throw new IllegalStateException("HTTP " + resp.statusCode() + " for " + url);
        return resp.body();
    }
}
