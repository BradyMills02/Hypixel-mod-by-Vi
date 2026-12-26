package vi.modid.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.alerts.Alerts;
import vi.modid.cakes.CakeReminderFeature;
import vi.modid.cakes.CakeTimers;
import vi.modid.core.SafeFiles;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Reads the "Yum!" chat lines, keeps the cake timers in config/skyhub_cakes.json (real time, so they run on while the
 * game is closed) and gives the reminders. Cakes are kept per SkyBlock profile, from Hypixel's "Profile ID" line.
 */
public final class CakeReminderClient {
    private static final Pattern PROFILE = Pattern.compile("^Profile ID: ([0-9a-fA-F-]{32,36})$");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    /** Let the join messages pass first, so a reminder is not lost among them. */
    private static final long SETTLE_MS = 10_000;
    private static final long PANEL_MS = 3 * 3_600_000L;

    /** What the file holds. */
    private static final class Saved {
        String lastProfile = "";
        Map<String, CakeTimers.Plate> profiles;
    }

    private static final CakeTimers TIMERS = new CakeTimers();
    private static CakeReminderFeature feature;
    private static Path file;
    private static String profile = "";
    private static int ticks;
    /** Epoch ms we arrived on this SkyBlock server; 0 = not on SkyBlock. */
    private static long arrivedAt;
    private static ItemStack icon;

    private CakeReminderClient() {}

    public static void register(CakeReminderFeature f, Path configDir) {
        feature = f;
        file = configDir.resolve("skyhub_cakes.json");
        Saved saved = SafeFiles.readJson(file, GSON, new TypeToken<Saved>() {}.getType(), SkyHubClient.LOGGER);
        if (saved != null) {
            TIMERS.load(saved.profiles);
            if (saved.lastProfile != null) profile = saved.lastProfile;
        }
        ChatFeed.register((message, overlay) -> {
            if (!overlay) onChat(Text.strip(message.getString()));
        });
        ClientTickEvents.END_CLIENT_TICK.register(CakeReminderClient::tick);
        HudManager.register(new HudWidget("Century Cakes", f.x, f.y, f.scale, CakeReminderClient::hudVisible, CakeReminderClient::panel)
                .where(HudWidget.Where.ANYWHERE).when(HudWidget.When.ALWAYS));
    }

    /** Cakes are remembered even while the feature is off, so turning it back on starts with the right times. */
    private static void onChat(String line) {
        Matcher id = PROFILE.matcher(line);
        if (id.matches()) {
            if (!id.group(1).equals(profile)) {
                profile = id.group(1);
                save();
            }
            return;
        }
        if (!line.contains("Yum!")) return;
        CakeTimers.Eaten cake = CakeTimers.parse(line);
        boolean alpha = onAlpha();
        if (feature.debug.get()) SkyHubClient.LOGGER.info("[century cakes] '{}' -> {}{}", line, cake, alpha ? " (Alpha, not counted)" : "");
        if (cake == null || alpha) return;
        TIMERS.eat(profile, cake, System.currentTimeMillis());
        save();
    }

    /** The Alpha server's profiles are copies with the same ID; cakes eaten there don't count on the real one. */
    private static boolean onAlpha() {
        var server = Minecraft.getInstance().getCurrentServer();
        return server != null && server.ip.toLowerCase(Locale.ROOT).contains("alpha");
    }

    private static void tick(Minecraft mc) {
        if (++ticks % 20 != 0) return;
        long now = System.currentTimeMillis();
        String island = SkyBlockLocation.island();
        if (mc.player == null || island.isEmpty() || onAlpha()) { arrivedAt = 0; return; }
        if (arrivedAt == 0) arrivedAt = now;
        if (!feature.isEnabled() || now - arrivedAt < SETTLE_MS) return;
        if (feature.holdInRuns.get() && inRun(island)) return;

        boolean changed = TIMERS.tidy(profile, now);
        CakeTimers.Reminder r = TIMERS.due(profile, now,
                (long) (feature.earlyMin.get() * 60_000), (long) (feature.repeatMin.get() * 60_000));
        if (r != null) remind(r, now);
        if (changed || r != null) save();
    }

    private static boolean inRun(String island) {
        String i = island.toLowerCase(Locale.ROOT);
        return i.contains("catacombs") || i.contains("kuudra");
    }

    private static void remind(CakeTimers.Reminder r, long now) {
        boolean over = r.kind() == CakeTimers.Kind.OVER;
        boolean one = r.stats().size() == 1;
        String cakes = CakeTimers.describe(r.stats());
        String what = over ? cakes + " ran out!"
                : cakes + (one ? " runs" : " run") + " out in " + format(r.endsAt() - now);
        if (feature.debug.get()) SkyHubClient.LOGGER.info("[century cakes] reminder: {} {}", what, r.stats());
        if (feature.screen.get()) Alerts.show(what, over ? RED : ORANGE, false);
        if (feature.sound.get()) Alerts.ding(over ? 0.8f : 1.2f);
        if (feature.chat.get()) Chat.say((over ? "§c" : "§6") + what + " §7Eat " + (one ? "it" : "them") + " again for another 48 hours.");
    }

    /** Called by the "Forget" button. */
    public static void forget() {
        TIMERS.forget(profile);
        save();
        Chat.say("Forgot this profile's Century Cakes. They count again the next time you eat them.");
    }

    // ------------------------------------------------------------ panel

    private static boolean hudVisible() {
        if (feature == null || !feature.isEnabled() || CakeReminderFeature.NEVER.equals(feature.showHud.get())) return false;
        CakeTimers.Plate p = TIMERS.plate(profile);
        if (p == null || p.ends.isEmpty() || SkyBlockLocation.island().isEmpty()) return false;
        if (CakeReminderFeature.ALWAYS.equals(feature.showHud.get())) return true;
        long now = System.currentTimeMillis();
        long next = CakeTimers.nextEnd(p, now);
        return next > 0 && next - now <= PANEL_MS || !CakeTimers.over(p, now).isEmpty();
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.CAKE);
        Panel panel = new Panel("Century Cakes", GOLD, icon);
        CakeTimers.Plate p = TIMERS.plate(profile);
        if (preview || p == null) {
            panel.line("Active", LABEL, "", WHITE, "19/20", ORANGE);
            panel.line("Next runs out in", LABEL, "", WHITE, "1h 24m", GOLD);
            panel.line("Ran out", LABEL, "", WHITE, "Magic Find", RED);
            return panel.build();
        }
        long now = System.currentTimeMillis();
        List<String> over = CakeTimers.over(p, now);
        long next = CakeTimers.nextEnd(p, now);
        int all = p.ends.size();
        panel.line("Active", LABEL, "", WHITE, all - over.size() + "/" + all, over.isEmpty() ? GREEN : over.size() == all ? RED : ORANGE);
        if (next > 0) panel.line("Next runs out in", LABEL, "", WHITE, format(next - now), next - now <= PANEL_MS ? ORANGE : WHITE);
        if (!over.isEmpty()) panel.line("Ran out", LABEL, "", WHITE, over.size() == 1 ? over.get(0) : over.size() + " cakes", RED);
        return panel.build();
    }

    /** "1d 4h", "3h 05m", "12m"; never "0m" while time is left. */
    private static String format(long ms) {
        long m = Math.max(1, (ms + 59_999) / 60_000);
        if (m >= 24 * 60) return m / (24 * 60) + "d " + m / 60 % 24 + "h";
        if (m >= 60) return String.format(Locale.ROOT, "%dh %02dm", m / 60, m % 60);
        return m + "m";
    }

    private static void save() {
        Saved s = new Saved();
        s.lastProfile = profile;
        s.profiles = TIMERS.plates();
        try {
            SafeFiles.write(file, GSON.toJson(s));
        } catch (IOException e) {
            SkyHubClient.LOGGER.warn("Could not save {}", file, e);
        }
    }
}
