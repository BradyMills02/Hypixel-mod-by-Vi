package vi.modid.hunting.planner;

import vi.modid.core.Profiles;
import vi.modid.core.SafeFiles;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import vi.modid.skyblock.TabList;

/** Strength and Crit Damage from the tab list "Stats:" widget, remembered between sessions. */
public final class PlayerStats {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Pattern STRENGTH = Pattern.compile("^\\s*Strength:\\D{0,4}(\\d[\\d,]*)");
    private static final Pattern CRIT = Pattern.compile("^\\s*Crit Damage:\\D{0,4}(\\d[\\d,]*)");

    private static final class Saved {
        Double strength, critDamage;
    }

    private static Saved saved;
    private static int ticks;

    private PlayerStats() {}

    private static Path file() {
        return Profiles.file("skyhub_shard_planner_stats.json");
    }

    private static Saved saved() {
        if (saved != null) return saved;
        saved = SafeFiles.readJson(file(), new Gson(), Saved.class, LOGGER);
        if (saved == null) saved = new Saved();
        return saved;
    }

    /** Written on every change, so a profile change only has to read the other file. */
    public static void init() { Profiles.store(() -> {}, () -> saved = null); }

    /** Call every client tick; reads the tab list every five seconds. */
    public static void tick(Minecraft mc) {
        if (++ticks % 100 == 0) read(mc);
    }

    static void read(Minecraft mc) {
        Saved s = saved();
        boolean changed = false;
        for (String line : TabList.lines(mc)) {
            Matcher m = STRENGTH.matcher(line);
            if (m.find()) {
                double v = Double.parseDouble(m.group(1).replace(",", ""));
                changed |= s.strength == null || s.strength != v;
                s.strength = v;
            }
            m = CRIT.matcher(line);
            if (m.find()) {
                double v = Double.parseDouble(m.group(1).replace(",", ""));
                changed |= s.critDamage == null || s.critDamage != v;
                s.critDamage = v;
            }
        }
        if (!changed) return;
        try {
            SafeFiles.write(file(), new Gson().toJson(s));
        } catch (Exception e) {
            LOGGER.warn("Could not save {}", file(), e);
        }
    }

    static Ranking.Stats current() {
        Saved s = saved();
        return new Ranking.Stats(s.strength != null ? s.strength : Ranking.Stats.DEFAULT.strength(),
                s.critDamage != null ? s.critDamage : Ranking.Stats.DEFAULT.critDamage());
    }

    static String note() {
        Saved s = saved();
        Ranking.Stats c = current();
        String values = Math.round(c.strength()) + " Strength and " + Math.round(c.critDamage()) + " Crit Damage";
        if (s.strength != null && s.critDamage != null) return "Using your " + values;
        String why = ". Turn on the Stats widget in /tab to use yours.";
        return (s.strength == null && s.critDamage == null ? "Using default " : "Partly using defaults: ")
                + values + why;
    }
}
