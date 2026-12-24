package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.alerts.Alerts;
import vi.modid.farming.PestSwapFeature;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.TabList;
import vi.modid.skyblock.Text;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Pest farming loop: farm with your fortune pet, swap to your pest chance pet (and Pesthunter equipment + Pest Vest)
 * just before the pest cooldown ends so the spawn gets the bonus pest chance, swap to your killing pet when pests
 * spawn, then back to farming once they're all dead.
 *
 * Reads the Garden tab list "Pests:" widget, which looks like (from memory, unconfirmed; the debug toggle logs it):
 *   Pests:
 *    Alive: 3
 *    Infested Plots: 5, 6
 *    Cooldown: 1m 30s   (or READY, or MAX PESTS)
 * If the widget is hidden it falls back to timing from the last "Pests have spawned" chat line.
 * The tab list can lag behind chat and can miss a line for a moment, so neither one alone ends a phase.
 */
public final class PestSwapClient {
    private enum Phase { FARM, CHANCE, KILL }

    private static final Pattern ALIVE = Pattern.compile("(?i)^Alive:\\s*(\\d+)");
    private static final Pattern COOLDOWN = Pattern.compile("(?i)^Cooldown:\\s*(.+)$");
    private static final Pattern PART = Pattern.compile("(\\d+)\\s*([hms])");
    private static final Pattern CLOCK = Pattern.compile("^(\\d+):(\\d{2})$");
    private static final long UNKNOWN = Long.MIN_VALUE;
    private static final long TAB_SLOW_MS = 10_000; // by now the tab list has caught up with chat

    private static PestSwapFeature feature;
    private static Phase phase = Phase.FARM;
    private static int ticks;
    private static int alive = -1;            // -1 = tab list doesn't show it
    private static boolean morePests;         // the number alive went up in the last look
    private static long aliveAt, cooldownAt;  // when the tab list last showed each of them
    private static long cooldownMs = UNKNOWN; // ms left; 0 = ready; -1 = max pests
    private static long cooldownReadAt;
    private static long lastParsed = UNKNOWN;
    private static long lastSpawnAt;          // also for the fallback timer
    private static String spawned = "Pests";  // "3 pests in Plot 5", from the last spawn line
    private static boolean oldCount, oldCooldown; // the tab list may still show the numbers from before the last spawn
    private static boolean cooldownRan;       // the cooldown was seen running since the last spawn
    private static String lastLog = "";
    private static ItemStack icon;

    private PestSwapClient() {}

    public static void register(PestSwapFeature f) {
        feature = f;
        ClientTickEvents.END_CLIENT_TICK.register(PestSwapClient::tick);
        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (overlay || !feature.isEnabled()) return;
            String s = Text.strip(message.getString());
            if (s.contains(":") || !s.toLowerCase(Locale.ROOT).contains("pest")) return;
            Matcher m = PestAlertClient.SPAWN.matcher(s);
            if (m.matches()) onSpawn(PestAlertClient.what(m), System.currentTimeMillis());
        });
        HudManager.register(new HudWidget("Pest Loadout Swap", f.x, f.y, f.scale,
                () -> f.isEnabled() && f.hud.get() && SkyBlockLocation.is("Garden"), PestSwapClient::panel)
                .where(HudWidget.Where.GARDEN).when(HudWidget.When.ALWAYS));
    }

    /** True if the next spawn line pops up a swap alert. That one names the plot too, so Pest Alert leaves it to this. */
    static boolean willPopUp() { return feature != null && feature.isEnabled() && feature.screen.get() && phase != Phase.KILL; }

    private static void onSpawn(String what, long now) {
        lastSpawnAt = now;
        spawned = what;
        oldCount = oldCooldown = true;
        cooldownRan = false;
        if (feature.debug.get()) SkyHubClient.LOGGER.info("[pest swap] spawned: {}", what);
        enter(Phase.KILL);
    }

    private static void tick(Minecraft mc) {
        if (feature == null || !feature.isEnabled() || mc.player == null) return;
        if (++ticks % 10 != 0) return;
        if (!SkyBlockLocation.is("Garden")) { phase = Phase.FARM; return; }
        long now = System.currentTimeMillis();
        readTab(TabList.lines(mc), now);
        step(now);
    }

    private static void step(long now) {
        boolean soon = nearlyReady(now), caughtUp = now - lastSpawnAt > TAB_SLOW_MS;
        if (alive > 0 || caughtUp) oldCount = false;
        if (!soon || caughtUp) oldCooldown = false;
        soon &= !oldCooldown;
        if (!soon && cooldownLeft(now) > 0) cooldownRan = true;

        switch (phase) {
            case FARM -> { if (soon) enter(Phase.CHANCE); }
            case CHANCE -> { if (morePests) onSpawn("Pests", now); } // showed up without a chat line we recognised
            case KILL -> {
                boolean dead = alive == 0 && !oldCount || alive < 0 && now - lastSpawnAt > feature.fallbackKill.get() * 1000;
                // with pests still alive too: the next ones spawn anyway (but not in the middle of clearing MAX PESTS)
                if (soon && (dead || cooldownRan)) enter(Phase.CHANCE);
                else if (dead) enter(Phase.FARM);
            }
        }
    }

    private static boolean nearlyReady(long now) {
        long left = cooldownLeft(now);
        return left != UNKNOWN && left >= 0 && left <= feature.lead.get() * 1000;
    }

    /** Ms until pests can spawn again, UNKNOWN if we can't tell, -1 at max pests. */
    private static long cooldownLeft(long now) {
        if (cooldownMs != UNKNOWN) return cooldownMs <= 0 ? cooldownMs : Math.max(0, cooldownMs - (now - cooldownReadAt));
        if (lastSpawnAt == 0) return UNKNOWN;
        return Math.max(0, (long) (feature.fallbackCooldown.get() * 1000) - (now - lastSpawnAt));
    }

    private static void readTab(List<String> tab, long now) {
        List<String> sec = TabList.section(tab, "Pests", 8);
        if (feature.debug.get()) {
            String s = sec.toString();
            if (!s.equals(lastLog)) { lastLog = s; SkyHubClient.LOGGER.info("[pest swap] tab {}", s); }
        }
        int a = -1;
        long cd = UNKNOWN;
        for (String line : sec) {
            Matcher m = ALIVE.matcher(line);
            if (m.find()) a = Integer.parseInt(m.group(1));
            m = COOLDOWN.matcher(line);
            if (m.matches()) cd = parseCooldown(m.group(1).trim());
        }
        // a line that is missing for a moment keeps its last number
        morePests = alive >= 0 && a > alive;
        if (a >= 0) aliveAt = now;
        if (a >= 0 || now - aliveAt > TAB_SLOW_MS) alive = a;
        if (cd != UNKNOWN) cooldownAt = now;
        else if (now - cooldownAt <= TAB_SLOW_MS) return;
        // Restart the local countdown only when the tab text changes, so it ticks smoothly between tab updates
        // (and doesn't jump around if Hypixel only shows whole minutes).
        if (cd != lastParsed) {
            lastParsed = cd;
            cooldownMs = cd;
            cooldownReadAt = now;
        }
    }

    static long parseCooldown(String s) {
        String u = s.toUpperCase(Locale.ROOT);
        if (u.contains("READY")) return 0;
        if (u.contains("MAX")) return -1;
        Matcher c = CLOCK.matcher(s);
        if (c.matches()) return (Integer.parseInt(c.group(1)) * 60L + Integer.parseInt(c.group(2))) * 1000;
        Matcher m = PART.matcher(s.toLowerCase(Locale.ROOT));
        long total = 0;
        boolean any = false;
        while (m.find()) {
            any = true;
            long n = Long.parseLong(m.group(1));
            total += switch (m.group(2)) { case "h" -> n * 3600; case "m" -> n * 60; default -> n; };
        }
        return any ? total * 1000 : UNKNOWN;
    }

    private static void enter(Phase p) {
        if (phase == p) return;
        phase = p;
        if (feature.debug.get()) SkyHubClient.LOGGER.info("[pest swap] phase -> {} (alive={}, cd={})", p, alive, cooldownMs);
        String msg = swapText(p);
        if (feature.screen.get()) Alerts.show(msg, color(p), false);
        if (feature.sound.get()) Alerts.ding(p == Phase.KILL ? 1.4f : p == Phase.CHANCE ? 1.0f : 0.7f);
    }

    private static String swapText(Phase p) {
        boolean eq = feature.equipment.get();
        return switch (p) {
            case CHANCE -> "Swap to " + feature.chancePet.get() + (eq ? " + Pesthunter" : "") + "!";
            case KILL -> spawned + "! Swap to " + feature.killPet.get() + (eq ? " + Blossom" : "") + "!";
            case FARM -> "Swap back to " + feature.farmPet.get() + "!";
        };
    }

    private static int color(Phase p) {
        return switch (p) { case CHANCE -> GOLD; case KILL -> RED; case FARM -> GREEN; };
    }

    private static String fmt(long ms) {
        long s = (ms + 999) / 1000;
        return s / 60 + ":" + String.format("%02d", s % 60);
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.WHEAT);
        Panel p = new Panel("Pests", LIME, icon);
        if (preview) {
            p.line("Cooldown", LABEL, "", WHITE, "0:42", WHITE);
            p.line("Alive", LABEL, "", WHITE, "0", WHITE);
            p.line("Now", LABEL, "", WHITE, "Mooshroom Cow", GREEN);
            return p.build();
        }
        long left = cooldownLeft(System.currentTimeMillis());
        String cd = left == UNKNOWN ? "?" : left < 0 ? "MAX PESTS" : left == 0 ? "READY" : fmt(left);
        p.line("Cooldown", LABEL, "", WHITE, cd, left == 0 ? GREEN : left < 0 ? RED : WHITE);
        if (alive >= 0) p.line("Alive", LABEL, "", WHITE, String.valueOf(alive), alive > 0 ? RED : WHITE);
        String now = switch (phase) {
            case CHANCE -> feature.chancePet.get();
            case KILL -> feature.killPet.get();
            case FARM -> feature.farmPet.get();
        };
        p.line("Now", LABEL, "", WHITE, now, color(phase));
        if (cooldownMs == UNKNOWN && lastSpawnAt == 0) p.note("Turn on the Pests tab widget (/widgets)", GRAY);
        return p.build();
    }
}
