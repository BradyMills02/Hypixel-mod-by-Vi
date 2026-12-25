package vi.modid.mining;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * Fetches Bazaar prices from Hypixel's public API (no key needed) every couple of minutes.
 * Keeps a human-readable status string so the HUD can say WHY prices are missing.
 */
public final class BazaarPrices {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final URI URL = URI.create("https://api.hypixel.net/v2/skyblock/bazaar");
    private static final long INTERVAL_MS = 120_000, RETRY_MS = 20_000;

    // static: every feature makes its own BazaarPrices, but they all share one download
    private static final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build();
    private static volatile Map<String, double[]> prices = Map.of(); // id -> {instantSell, sellOffer}
    private static volatile boolean loaded;
    private static volatile boolean inFlight;
    private static volatile long nextAttempt;
    private static volatile long lastOk;
    private static volatile String status = "Waiting to fetch prices...";

    /** Call every tick; does a network call at most every INTERVAL_MS, off the game thread. */
    public void tick() {
        long now = System.currentTimeMillis();
        if (inFlight || now < nextAttempt) return;
        inFlight = true;
        nextAttempt = now + INTERVAL_MS;
        if (!loaded) status = "Fetching Bazaar prices...";
        HttpRequest req = HttpRequest.newBuilder(URL).timeout(Duration.ofSeconds(20))
                .header("User-Agent", "Mozilla/5.0 (ModByVi; Minecraft)")
                .header("Accept", "application/json").GET().build();
        http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                .thenAccept(this::handle)
                .whenComplete((v, err) -> {
                    inFlight = false;
                    if (err != null) {
                        Throwable t = err.getCause() != null ? err.getCause() : err;
                        status = (loaded ? "Price refresh failed (using old prices): " : "Price fetch failed: ") + t.getMessage();
                        LOGGER.warn("Bazaar fetch failed", t);
                        nextAttempt = System.currentTimeMillis() + RETRY_MS;
                    }
                });
    }

    /** Forces a fetch on the next tick (used by the "Refresh Prices" button). */
    public void refreshNow() { nextAttempt = 0; }

    private void handle(HttpResponse<String> resp) {
        try {
            if (resp.statusCode() != 200) {
                throw new RuntimeException(new IOException("HTTP " + resp.statusCode()));
            }
            JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
            if (root.has("success") && !root.get("success").getAsBoolean()) {
                throw new RuntimeException(new IOException("API said success=false"));
            }
            JsonObject products = root.getAsJsonObject("products");
            Map<String, double[]> m = new HashMap<>();
            for (var e : products.entrySet()) {
                JsonObject p = e.getValue().getAsJsonObject();
                JsonObject q = p.has("quick_status") ? p.getAsJsonObject("quick_status") : null;
                // Hypixel's names are back to front: buy_summary is the SELL OFFERS (cheapest first, what an
                // instant buy pays) and sell_summary is the BUY ORDERS (highest first, what an instant sell gets).
                double instantSell = top(p, "sell_summary");
                double sellOffer = top(p, "buy_summary");
                if (q != null) {
                    if (instantSell <= 0) instantSell = num(q, "sellPrice");
                    if (sellOffer <= 0) sellOffer = num(q, "buyPrice");
                }
                m.put(e.getKey(), new double[]{instantSell, sellOffer});
            }
            prices = m;
            loaded = true;
            lastOk = System.currentTimeMillis();
            status = "Prices OK (" + m.size() + " items)";
            LOGGER.info("Bazaar prices loaded: {} products", m.size());
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    private static double top(JsonObject product, String key) {
        if (!product.has(key) || !product.get(key).isJsonArray()) return 0;
        JsonArray a = product.getAsJsonArray(key);
        if (a.isEmpty()) return 0;
        return num(a.get(0).getAsJsonObject(), "pricePerUnit");
    }

    private static double num(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? 0 : e.getAsDouble();
    }

    public boolean isLoaded() { return loaded; }
    /** Every product id from the last fetch. */
    public java.util.Set<String> ids() { return java.util.Collections.unmodifiableSet(prices.keySet()); }
    public String status() { return status; }
    public long lastOk() { return lastOk; }

    /** False only when prices are loaded and this product isn't on the Bazaar. */
    public boolean available(String id) { return !loaded || prices.containsKey(id); }

    /** True when we have a real, non-zero price for this id. */
    public boolean hasPrice(String id, boolean sellOffer) { return price(id, sellOffer) > 0; }

    /** What buying one right now costs (the cheapest sell offer). */
    public double instantBuy(String id) { return price(id, true); }

    /** Roughly what a buy order costs (the best buy order, i.e. the instant-sell price). */
    public double buyOrder(String id) { return price(id, false); }

    /** sellOffer=false: instant-sell price. sellOffer=true: price of the cheapest sell offer. */
    public double price(String id, boolean sellOffer) {
        double[] p = prices.get(id);
        return p == null ? 0 : p[sellOffer ? 1 : 0];
    }
}
