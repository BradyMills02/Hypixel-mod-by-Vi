package vi.modid.core;

import com.google.gson.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Saves/loads every feature's enabled state and settings to config/skyhub.json. */
public final class ConfigManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Path file;

    private ConfigManager() {}

    public static void init(Path configDir) {
        file = configDir.resolve("skyhub.json");
        load();
    }

    public static void load() {
        if (file == null || !Files.exists(file)) return;
        boolean damaged = false;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            Double oldTax = OldTaxRates.find(root); // before the loop, so a saved bazaar_tax still wins
            if (oldTax != null) Features.MOD_SETTINGS.bazaarTax.set(oldTax);
            for (Feature f : FeatureRegistry.all()) {
                if (!root.has(f.id())) continue;
                try {
                    JsonObject o = root.getAsJsonObject(f.id());
                    if (o.has("enabled")) f.setEnabled(o.get("enabled").getAsBoolean());
                    if (!o.has("settings")) continue;
                    JsonObject s = o.getAsJsonObject("settings");
                    for (Setting<?> st : f.settings()) {
                        if (!s.has(st.id())) continue;
                        try { st.fromJson(s.get(st.id())); }
                        catch (RuntimeException ex) { LOGGER.warn("Bad value for {}.{}", f.id(), st.id()); damaged = true; }
                    }
                } catch (RuntimeException ex) {
                    LOGGER.warn("Bad config entry for {}", f.id(), ex);
                    damaged = true;
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not read config, using defaults", e);
            damaged = true;
        }
        if (damaged) SafeFiles.backUp(file, LOGGER);
    }

    public static void save() {
        if (file == null) return;
        JsonObject root = new JsonObject();
        for (Feature f : FeatureRegistry.all()) {
            JsonObject o = new JsonObject();
            o.addProperty("enabled", f.isEnabled());
            JsonObject s = new JsonObject();
            for (Setting<?> st : f.settings()) if (st.persistent()) s.add(st.id(), st.toJson());
            o.add("settings", s);
            root.add(f.id(), o);
        }
        try {
            SafeFiles.write(file, GSON.toJson(root));
        } catch (IOException e) {
            LOGGER.warn("Could not save config", e);
        }
    }
}
