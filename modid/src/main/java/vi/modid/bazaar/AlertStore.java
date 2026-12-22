package vi.modid.bazaar;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** The saved alerts (config/skyhub_bazaar_alerts.json). Game thread only. */
public final class AlertStore {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final List<PriceAlert> ALERTS = new ArrayList<>();
    private static Path file;

    private AlertStore() {}

    public static List<PriceAlert> alerts() { return ALERTS; }

    public static boolean anyEnabled() {
        for (PriceAlert a : ALERTS) if (a.enabled) return true;
        return false;
    }

    public static void init(Path configDir) {
        file = configDir.resolve("skyhub_bazaar_alerts.json");
        ALERTS.clear();
        if (!Files.exists(file)) return;
        try (Reader r = Files.newBufferedReader(file)) {
            for (JsonElement el : JsonParser.parseReader(r).getAsJsonObject().getAsJsonArray("alerts")) {
                try {
                    JsonObject o = el.getAsJsonObject();
                    double target = o.get("target").getAsDouble();
                    if (!(target > 0)) continue;
                    PriceAlert a = new PriceAlert(o.get("id").getAsString(),
                            !"instant_sell".equals(o.get("watch").getAsString()),
                            "above".equals(o.get("direction").getAsString()), target);
                    a.enabled = !o.has("enabled") || o.get("enabled").getAsBoolean();
                    a.armed = !o.has("armed") || o.get("armed").getAsBoolean();
                    a.firing = o.has("firing") && o.get("firing").getAsBoolean();
                    if (o.has("key")) a.key = o.get("key").getAsString();
                    ALERTS.add(a);
                } catch (RuntimeException e) {
                    LOGGER.warn("Skipping a bad price alert: {}", el, e);
                    backUp(); // the next save would drop it
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Could not read {}, keeping a copy as .bad", file, e);
            backUp();
        }
    }

    private static void backUp() {
        try {
            Files.copy(file, file.resolveSibling(file.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOGGER.warn("Could not back up {}", file, e);
        }
    }

    public static void add(PriceAlert a) {
        ALERTS.add(a);
        save();
    }

    public static void remove(PriceAlert a) {
        ALERTS.remove(a);
        save();
    }

    /** Dismisses the firing alert with this key. Returns it, or null if there is none. */
    public static PriceAlert dismiss(String key) {
        for (PriceAlert a : ALERTS) {
            if (a.key.equals(key) && AlertLogic.dismiss(a)) {
                save();
                return a;
            }
        }
        return null;
    }

    public static void save() {
        if (file == null) return;
        JsonArray arr = new JsonArray();
        for (PriceAlert a : ALERTS) {
            JsonObject o = new JsonObject();
            o.addProperty("key", a.key);
            o.addProperty("id", a.id);
            o.addProperty("watch", a.instantBuy ? "instant_buy" : "instant_sell");
            o.addProperty("direction", a.above ? "above" : "below");
            o.addProperty("target", a.target);
            o.addProperty("enabled", a.enabled);
            o.addProperty("armed", a.armed);
            o.addProperty("firing", a.firing);
            arr.add(o);
        }
        JsonObject root = new JsonObject();
        root.add("alerts", arr);
        // write beside the file, then swap, so a crash mid-write cannot leave it half written
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.writeString(tmp, GSON.toJson(root));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOGGER.warn("Could not save {}", file, e);
        }
    }
}
