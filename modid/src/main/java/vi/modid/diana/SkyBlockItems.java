package vi.modid.diana;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * Hypixel's public item list (no API key needed): every SkyBlock item's id, display name and
 * NPC sell price. Used to price drops at NPC value and to find the right Bazaar id for a name.
 * Fetched once at startup and every 6 hours, off the game thread.
 */
public final class SkyBlockItems {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final URI URL = URI.create("https://api.hypixel.net/v2/resources/skyblock/items");
    private static final long INTERVAL_MS = 6 * 3_600_000L, RETRY_MS = 60_000;

    /** material: Hypixel's (old Bukkit) material name, skin: base64 head texture or null,
     *  itemModel: item_model id or "", color: leather RGB or -1. */
    public record Info(String id, double npcPrice, String tier, String name, String material, int durability, String skin,
                       String itemModel, int color, boolean glowing) {}

    /** One list shared by the fishing, foraging and rare-drop features (Diana keeps its own). */
    public static final SkyBlockItems SHARED = new SkyBlockItems();

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private volatile Map<String, Info> byName = Map.of(); // DianaChat.norm(name) -> info
    private volatile Map<String, Info> byId = Map.of();
    private volatile boolean inFlight, loaded;
    private volatile long nextAttempt;
    private volatile String error = "";

    public void tick() {
        long now = System.currentTimeMillis();
        if (inFlight || now < nextAttempt) return;
        inFlight = true;
        nextAttempt = now + INTERVAL_MS;
        HttpRequest req = HttpRequest.newBuilder(URL).timeout(Duration.ofSeconds(30))
                .header("User-Agent", "Mozilla/5.0 (ModByVi; Minecraft)")
                .header("Accept", "application/json").GET().build();
        http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                .thenAccept(this::handle)
                .whenComplete((v, err) -> {
                    inFlight = false;
                    if (err != null) {
                        Throwable t = err.getCause() != null ? err.getCause() : err;
                        error = String.valueOf(t.getMessage());
                        LOGGER.warn("SkyBlock item list fetch failed", err);
                        nextAttempt = System.currentTimeMillis() + RETRY_MS;
                    }
                });
    }

    public void refreshNow() { nextAttempt = 0; }

    private void handle(HttpResponse<String> resp) {
        if (resp.statusCode() != 200) throw new RuntimeException("HTTP " + resp.statusCode());
        JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
        Map<String, Info> m = new HashMap<>(), ids = new HashMap<>();
        for (JsonElement el : root.getAsJsonArray("items")) {
            JsonObject o = el.getAsJsonObject();
            if (!o.has("id") || !o.has("name")) continue;
            double npc = o.has("npc_sell_price") ? o.get("npc_sell_price").getAsDouble() : 0;
            String tier = o.has("tier") ? o.get("tier").getAsString() : "COMMON";
            String name = DianaChat.clean(o.get("name").getAsString());
            String material = o.has("material") ? o.get("material").getAsString() : "";
            int durability = o.has("durability") ? o.get("durability").getAsInt() : 0;
            String skin = null;
            if (o.has("skin")) {
                JsonElement sk = o.get("skin");
                if (sk.isJsonPrimitive()) skin = sk.getAsString();
                else if (sk.isJsonObject() && sk.getAsJsonObject().has("value")) skin = sk.getAsJsonObject().get("value").getAsString();
            }
            String itemModel = o.has("item_model") ? o.get("item_model").getAsString() : "";
            int color = o.has("color") ? rgb(o.get("color").getAsString()) : -1;
            boolean glowing = o.has("glowing") && o.get("glowing").getAsBoolean();
            Info info = new Info(o.get("id").getAsString(), npc, tier, name, material, durability, skin,
                    itemModel, color, glowing);
            m.putIfAbsent(DianaChat.norm(name), info);
            ids.put(info.id(), info);
        }
        byName = m;
        byId = ids;
        loaded = true;
        LOGGER.info("SkyBlock item list loaded: {} items", m.size());
    }

    /** "139,0,0" -> 0x8B0000, or -1 if it is not three numbers. */
    private static int rgb(String s) {
        String[] p = s.split(",");
        if (p.length != 3) return -1;
        try {
            return (Integer.parseInt(p[0].trim()) & 255) << 16 | (Integer.parseInt(p[1].trim()) & 255) << 8
                    | (Integer.parseInt(p[2].trim()) & 255);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public boolean loaded() { return loaded; }
    /** Why the last fetch failed, or "" if it has not. */
    public String error() { return error; }

    /** Info for an item by its display name, or null if unknown / not loaded yet. */
    public Info find(String name) { return byName.get(DianaChat.norm(name)); }

    /** Every item on the list; empty until it has loaded. */
    public java.util.Collection<Info> all() { return byId.values(); }

    /** Info for an item by its SkyBlock id, or null. */
    public Info byId(String id) { return byId.get(id); }
}
