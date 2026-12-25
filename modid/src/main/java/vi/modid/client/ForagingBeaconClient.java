package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.alerts.Alerts;
import vi.modid.foraging.ForagingBeaconFeature;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Foraging beacon reminder. Tuning the Galatea beacon gives everyone on the island +1 stack for 20 minutes, and each
 * stack wears off on its own timer. This watches the tab list beacon widget, which looks like (header wording from
 * other mods, the rest unconfirmed; the debug toggle logs it):
 *   Moonglade Beacon: 3 Stacks
 *    Cooldown: AVAILABLE   (or a time like 4m 12s)
 *    ...maybe a time-left line
 *
 * A popup shows when the stack count drops. Guards against false alarms: the count is only compared while you stay in
 * the same world with the widget showing, so changing servers, leaving Galatea or hiding the widget never fires it.
 * The widget can be missing from the tab list for a moment, which changes nothing.
 */
public final class ForagingBeaconClient {
    private static final Pattern HEADER = Pattern.compile("(?i)^(\\w+(?: \\w+)?) Beacon:\\s*(.*)$");
    private static final Pattern STACKS = Pattern.compile("(\\d+)\\s*Stacks?", Pattern.CASE_INSENSITIVE);
    private static final Pattern LABELLED = Pattern.compile("^([^:]+):\\s*(.+)$");
    private static final long UNKNOWN = Long.MIN_VALUE;
    private static final long NOT_KNOWN_EXPIRY = -1; // a stack that was already there when we started watching
    private static final long TAB_GAP_MS = 10_000;   // missing for longer than this = really gone

    private static ForagingBeaconFeature feature;
    private static int ticks;
    private static Object world;
    private static String beaconName = "Beacon";
    private static int stacks = -1;                // -1 = widget not seen in this world
    private static long seenAt;                    // when the widget was last there
    private static final Deque<Long> expiries = new ArrayDeque<>(); // oldest stack first; ms epoch or NOT_KNOWN_EXPIRY
    private static long warnedFor;                 // expiry we already gave the early warning for
    private static long tabTimeLeft = UNKNOWN, tabTimeReadAt;
    private static String lastTabTime = "";
    private static long cooldownLeft = UNKNOWN, cooldownReadAt; // 0 = available
    private static String lastCooldown = "";
    private static boolean cooldownSeen;           // it was on cooldown since the last "can be tuned again"
    private static String lastLog = "";
    private static ItemStack icon;

    private ForagingBeaconClient() {}

    public static void register(ForagingBeaconFeature f) {
        feature = f;
        ClientTickEvents.END_CLIENT_TICK.register(ForagingBeaconClient::tick);
        HudManager.register(new HudWidget("Beacon Reminder", f.x, f.y, f.scale,
                () -> f.isEnabled() && f.hud.get() && stacks >= 0, ForagingBeaconClient::panel)
                .where(HudWidget.Where.FORAGING).when(HudWidget.When.ALWAYS));
    }

    private static void tick(Minecraft mc) {
        if (feature == null || !feature.isEnabled() || mc.player == null || mc.level == null) return;
        if (++ticks % 10 != 0) return;
        if (mc.level != world) { world = mc.level; reset(); }

        look(vi.modid.skyblock.TabList.lines(mc), System.currentTimeMillis());
    }

    private static void look(List<String> tab, long t) {
        List<String> lines = TabListLines.beacon(tab);
        if (feature.debug.get()) {
            String s = lines.toString();
            if (!s.equals(lastLog)) { lastLog = s; SkyHubClient.LOGGER.info("[beacon] tab {}", s); }
        }
        Matcher h = lines.isEmpty() ? null : HEADER.matcher(lines.get(0));
        if (h == null || !h.matches()) {
            if (t - seenAt > TAB_GAP_MS) reset();
            return;
        }
        seenAt = t;
        beaconName = h.group(1) + " Beacon";
        Matcher sm = STACKS.matcher(h.group(2));
        int now = sm.find() ? Integer.parseInt(sm.group(1)) : 0;
        readDetails(lines.subList(1, lines.size()), t);

        if (stacks < 0) {
            // First look in this world: don't know when these stacks started, so no alert for them.
            for (int i = 0; i < now; i++) expiries.addLast(NOT_KNOWN_EXPIRY);
        } else if (now > stacks) {
            for (int i = stacks; i < now; i++) expiries.addLast(t + (long) (feature.stackMinutes.get() * 60_000));
        } else if (now < stacks) {
            for (int i = now; i < stacks && !expiries.isEmpty(); i++) expiries.removeFirst();
            onLost(stacks, now);
        }
        stacks = now;
        earlyWarning(t);
        readyCheck();
    }

    private static void reset() {
        stacks = -1;
        expiries.clear();
        tabTimeLeft = UNKNOWN; lastTabTime = "";
        cooldownLeft = UNKNOWN; lastCooldown = "";
    }

    /** Cooldown line and any time-left line under the header. */
    private static void readDetails(List<String> details, long now) {
        String cd = "", left = "";
        for (String line : details) {
            Matcher m = LABELLED.matcher(line);
            if (!m.matches()) continue;
            String label = m.group(1).toLowerCase(Locale.ROOT), value = m.group(2).trim();
            if (label.contains("cooldown")) cd = value;
            else if (label.contains("time") || label.contains("left") || label.contains("remain")
                    || label.contains("duration") || label.contains("expire")) left = value;
        }
        if (!cd.equals(lastCooldown)) {
            lastCooldown = cd;
            String u = cd.toUpperCase(Locale.ROOT);
            cooldownLeft = cd.isEmpty() ? UNKNOWN : u.contains("AVAILABLE") || u.contains("READY") ? 0 : positive(cd);
            cooldownReadAt = now;
        }
        if (!left.equals(lastTabTime)) {
            lastTabTime = left;
            tabTimeLeft = left.isEmpty() ? UNKNOWN : positive(left);
            tabTimeReadAt = now;
        }
    }

    private static long positive(String s) {
        long v = PestSwapClient.parseCooldown(s);
        return v > 0 ? v : UNKNOWN;
    }

    private static void onLost(int before, int after) {
        boolean allGone = after == 0;
        if (!allGone && ForagingBeaconFeature.ALL_GONE.equals(feature.when.get())) return;
        String msg = allGone ? beaconName + " wore off! Go tune it."
                : beaconName + " stack wore off (" + after + " left)";
        if (feature.debug.get()) SkyHubClient.LOGGER.info("[beacon] stacks {} -> {}", before, after);
        if (feature.screen.get()) Alerts.show(msg, allGone ? RED : GOLD, false);
        if (feature.sound.get()) Alerts.ding(allGone ? 0.7f : 1.0f);
    }

    /** Ms until the next stack wears off, UNKNOWN if we can't tell. */
    private static long nextWearOff(long now) {
        if (tabTimeLeft != UNKNOWN) return Math.max(0, tabTimeLeft - (now - tabTimeReadAt));
        Long first = expiries.peekFirst();
        if (first == null || first == NOT_KNOWN_EXPIRY) return UNKNOWN;
        return Math.max(0, first - now);
    }

    private static void earlyWarning(long now) {
        double lead = feature.lead.get();
        if (lead <= 0 || stacks <= 0) return;
        boolean last = stacks == 1;
        if (!last && ForagingBeaconFeature.ALL_GONE.equals(feature.when.get())) return;
        long left = nextWearOff(now);
        if (left == UNKNOWN || left <= 0 || left > lead * 1000) return;
        long key = (now + left) / 10_000; // same expiry within ~10s counts as already warned
        if (key == warnedFor) return;
        warnedFor = key;
        String msg = beaconName + (last ? " wears off" : " stack wears off") + " in " + (left + 999) / 1000 + "s";
        if (feature.screen.get()) Alerts.show(msg, ORANGE, false);
        if (feature.sound.get()) Alerts.ding(1.2f);
    }

    /** Once per cooldown: arriving on Galatea with the beacon ready is no news. */
    private static void readyCheck() {
        if (cooldownLeft > 0) cooldownSeen = true;
        if (cooldownLeft != 0 || !cooldownSeen) return;
        cooldownSeen = false;
        if (!feature.ready.get()) return;
        if (feature.screen.get()) Alerts.show(beaconName + " can be tuned again", GREEN, false);
        if (feature.sound.get()) Alerts.ding(1.5f);
    }

    private static String fmt(long ms) {
        long s = (ms + 999) / 1000;
        return s / 60 + ":" + String.format("%02d", s % 60);
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.BEACON);
        Panel p = new Panel("Beacon", AQUA, icon);
        if (preview) {
            p.line("Stacks", LABEL, "", WHITE, "3", WHITE);
            p.line("Next wears off", LABEL, "", WHITE, "12:40", WHITE);
            p.line("Tune", LABEL, "", WHITE, "Ready", GREEN);
            return p.build();
        }
        long now = System.currentTimeMillis();
        p.line("Stacks", LABEL, "", WHITE, String.valueOf(stacks), stacks == 0 ? RED : WHITE);
        if (stacks > 0) {
            long left = nextWearOff(now);
            p.line("Next wears off", LABEL, "", WHITE, left == UNKNOWN ? "?" : fmt(left),
                    left != UNKNOWN && left <= feature.lead.get() * 1000 ? ORANGE : WHITE);
        }
        if (cooldownLeft != UNKNOWN) {
            long cd = cooldownLeft == 0 ? 0 : Math.max(0, cooldownLeft - (now - cooldownReadAt));
            p.line("Tune", LABEL, "", WHITE, cd == 0 ? "Ready" : fmt(cd), cd == 0 ? GREEN : WHITE);
        }
        return p.build();
    }

    /** Finds the beacon widget: the "... Beacon: N Stacks" header and the indented lines under it. */
    static final class TabListLines {
        private TabListLines() {}

        static List<String> beacon(List<String> lines) {
            List<String> out = new ArrayList<>();
            for (int i = 0; i < lines.size(); i++) {
                String head = lines.get(i).trim();
                if (!HEADER.matcher(head).matches()) continue;
                out.add(head);
                for (int j = i + 1; j < lines.size() && out.size() < 8; j++) {
                    String raw = lines.get(j);
                    if (raw.isBlank() || !raw.startsWith(" ")) break;
                    out.add(raw.trim());
                }
                break;
            }
            return out;
        }
    }
}
