package vi.modid.fishing;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.skyblock.Text;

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
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Every sea creature with the chat line Hypixel shows when you catch it.
 * Data: SeaCreatures.json from SkyHanni-REPO (MIT, see assets/modbyvi/fishing/SKYHANNI_REPO_LICENSE.txt).
 * A copy ships in the jar; a fresh one is downloaded at most once a day into config/skyhub_fishing/.
 */
public final class SeaCreatureData {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final String URL = "https://raw.githubusercontent.com/hannibal002/SkyHanni-REPO/main/constants/SeaCreatures.json";
    private static final long REFRESH_MS = 24 * 3_600_000L;

    /** group: the SkyHanni pool, e.g. "MOONGLADE_MARSH"; rare: worth an alert (Thunder, Jawbus...). */
    public record SeaCreature(String name, String group, String rarity, boolean rare, String message) {}

    private static volatile List<SeaCreature> all = List.of();
    private static volatile Map<String, SeaCreature> byName = Map.of();
    private static Path file;
    private static volatile boolean downloading;

    private SeaCreatureData() {}

    public static void init(Path configDir) {
        Path dir = configDir.resolve("skyhub_fishing");
        try { Files.createDirectories(dir); } catch (Exception e) { LOGGER.warn("Could not create {}", dir, e); }
        file = dir.resolve("SeaCreatures.json");
        reload();
        refresh(false);
    }

    public static void reload() {
        try {
            if (file != null && Files.exists(file)) {
                try (Reader r = Files.newBufferedReader(file)) { load(r); return; }
            }
        } catch (Exception e) {
            LOGGER.warn("Bad {}, using the built-in sea creature list", file, e);
        }
        try (InputStream in = SeaCreatureData.class.getResourceAsStream("/assets/modbyvi/fishing/SeaCreatures.json")) {
            if (in == null) throw new IllegalStateException("missing SeaCreatures.json");
            load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (Exception e) {
            LOGGER.error("Could not load built-in sea creature list", e);
        }
    }

    static void load(Reader r) {
        JsonObject root = JsonParser.parseReader(r).getAsJsonObject();
        List<SeaCreature> list = new ArrayList<>();
        Map<String, SeaCreature> names = new HashMap<>();
        for (var group : root.entrySet()) {
            JsonObject g = group.getValue().getAsJsonObject();
            if (!g.has("sea_creatures")) continue;
            for (var e : g.getAsJsonObject("sea_creatures").entrySet()) {
                JsonObject c = e.getValue().getAsJsonObject();
                String msg = c.has("chat_message") ? Text.strip(c.get("chat_message").getAsString()) : "";
                String rarity = c.has("rarity") ? c.get("rarity").getAsString() : "COMMON";
                boolean rare = c.has("rare") && c.get("rare").getAsBoolean();
                SeaCreature sc = new SeaCreature(e.getKey(), group.getKey(), rarity, rare, msg);
                names.put(Text.norm(e.getKey()), sc);
                if (!msg.isEmpty()) list.add(sc);
                if (c.has("old_names")) for (JsonElement old : c.getAsJsonArray("old_names")) names.putIfAbsent(Text.norm(old.getAsString()), sc);
            }
        }
        // longest message first, so a message that contains another one wins
        list.sort(Comparator.comparingInt((SeaCreature s) -> s.message().length()).reversed());
        all = List.copyOf(list);
        byName = Map.copyOf(names);
        LOGGER.info("Sea creatures loaded: {}", list.size());
    }

    /** The sea creature whose catch message this chat line is, or null. */
    public static SeaCreature match(String plainLine) {
        String line = plainLine.trim();
        if (line.isEmpty()) return null;
        for (SeaCreature sc : all) if (line.equals(sc.message())) return sc; // first: Ragnarok's own line has a ": " in it
        if (line.contains(": ")) return null; // player chat / NPC dialogue
        for (SeaCreature sc : all) if (line.endsWith(sc.message())) return sc;
        return null;
    }

    public static SeaCreature byName(String name) { return byName.get(Text.norm(name)); }

    public static int count() { return all.size(); }

    /** "LAVA_CRIMSON_ISLE" -> "Lava Crimson Isle". */
    public static String groupLabel(String group) { return Text.titleCase(group); }

    /** Downloads a fresh list from GitHub if ours is more than a day old (force = always). */
    public static void refresh(boolean force) {
        if (file == null || downloading) return;
        try {
            if (!force && Files.exists(file) && System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis() < REFRESH_MS) return;
        } catch (Exception ignored) {}
        downloading = true;
        Thread t = new Thread(() -> {
            try {
                HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                        .followRedirects(HttpClient.Redirect.NORMAL).build();
                HttpResponse<String> resp = http.send(HttpRequest.newBuilder(URI.create(URL)).timeout(Duration.ofSeconds(30))
                        .header("User-Agent", "ModByVi").GET().build(), HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() != 200) throw new IllegalStateException("HTTP " + resp.statusCode());
                load(new java.io.StringReader(resp.body())); // validate before saving
                Files.writeString(file, resp.body());
            } catch (Exception e) {
                LOGGER.warn("Sea creature list download failed, keeping the current one", e);
                reload();
            } finally {
                downloading = false;
            }
        }, "skyhub-seacreatures");
        t.setDaemon(true);
        t.start();
    }
}
