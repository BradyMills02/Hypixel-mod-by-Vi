package vi.modid.dungeons;

import vi.modid.core.Profiles;
import com.google.gson.Gson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.SafeFiles;

import java.nio.file.Path;

/** Reward chest rerolls, saved per SkyBlock profile to skyhub_kismet.json. Every reroll uses one Kismet Feather. */
public final class KismetLog {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new Gson();

    /** unpriced = feathers used while their price was unknown (not part of coins). */
    public static final class Totals {
        public int rerolls, unpriced;
        public double coins;

        void add(double price) {
            rerolls++;
            if (price > 0) coins += price; else unpriced++;
        }
    }

    public final Totals session = new Totals();
    private Totals total = new Totals();
    private Path file;

    public void init() { Profiles.store(this::save, this::load); }

    private void load() {
        file = Profiles.file("skyhub_kismet.json");
        Totals t = SafeFiles.readJson(file, GSON, Totals.class, LOGGER);
        total = t == null ? new Totals() : t;
        clearSession();
    }

    public Totals total() { return total; }

    public void reroll(double featherPrice) {
        session.add(featherPrice);
        total.add(featherPrice);
        save();
    }

    public void reset() {
        total = new Totals();
        clearSession();
        save();
    }

    private void clearSession() {
        session.rerolls = session.unpriced = 0;
        session.coins = 0;
    }

    private void save() {
        if (file == null) return;
        try { SafeFiles.write(file, GSON.toJson(total)); }
        catch (Exception e) { LOGGER.warn("Could not save {}", file, e); }
    }
}
