package vi.modid.skyblock;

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
 * Auction house lowest BIN per SkyBlock item id, from Elite SkyBlock's public price list (the one SkyHanni
 * uses; no key), or NEU's older moulberry.codes list when that fails. Both use the same item ids.
 * Refreshed every 5 minutes, only while a feature asks for it (call tick()).
 * Hypixel's own API has no lowest-BIN endpoint, which is why this comes from a community source.
 */
public final class LowestBinPrices {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final URI[] URLS = {
            URI.create("https://api.eliteskyblock.com/resources/auctions/neu?mode=smooth"),
            URI.create("https://moulberry.codes/lowestbin.json")};
    private static final long INTERVAL_MS = 300_000, RETRY_MS = 60_000;
    public static final LowestBinPrices SHARED = new LowestBinPrices();

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private volatile Map<String, Double> prices = Map.of();
    private volatile boolean inFlight, loaded;
    private volatile long nextAttempt;
    private volatile int source; // index in URLS; moves on after a failure
    private volatile String status = "Waiting to fetch auction prices...";

    private LowestBinPrices() {}

    public void tick() {
        long now = System.currentTimeMillis();
        if (inFlight || now < nextAttempt) return;
        inFlight = true;
        nextAttempt = now + INTERVAL_MS;
        HttpRequest req = HttpRequest.newBuilder(URLS[source]).timeout(Duration.ofSeconds(30))
                .header("User-Agent", "Mozilla/5.0 (ModByVi; Minecraft)")
                .header("Accept", "application/json").GET().build();
        http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                .thenAccept(this::handle)
                .whenComplete((v, err) -> {
                    inFlight = false;
                    if (err != null) {
                        Throwable t = err.getCause() != null ? err.getCause() : err;
                        status = "Auction price fetch failed: " + t.getMessage();
                        LOGGER.warn("Lowest BIN fetch from {} failed: {}", req.uri().getHost(), t.toString());
                        source = (source + 1) % URLS.length;
                        nextAttempt = System.currentTimeMillis() + RETRY_MS;
                    }
                });
    }

    private void handle(HttpResponse<String> resp) {
        if (resp.statusCode() != 200) throw new RuntimeException("HTTP " + resp.statusCode());
        JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
        Map<String, Double> m = new HashMap<>();
        for (var e : root.entrySet()) {
            try { m.put(e.getKey(), e.getValue().getAsDouble()); } catch (RuntimeException ignored) {}
        }
        if (m.isEmpty()) throw new RuntimeException("empty price list");
        prices = m;
        loaded = true;
        status = "Auction prices OK (" + m.size() + " items)";
        LOGGER.info("Lowest BIN prices loaded: {} items", m.size());
    }

    /** Fetch again on the next tick. */
    public void refreshNow() { nextAttempt = 0; }

    public boolean isLoaded() { return loaded; }
    public String status() { return status; }

    /** Lowest BIN for this SkyBlock id, 0 if unknown. */
    public double price(String id) {
        Double p = prices.get(id);
        return p == null ? 0 : p;
    }
}
