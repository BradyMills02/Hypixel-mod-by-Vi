package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.alerts.Alerts;
import vi.modid.dungeons.DungeonRun;
import vi.modid.dungeons.TerminalsFeature;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * F7 / M7 Goldor phase progress, from lines like (wording from memory; Dungeon Debug Log writes the real ones):
 *   "Name activated a terminal! (3/7)"   "Name activated a lever! (5/7)"   "Name completed a device! (7/7)"
 *   "The gate has been destroyed!"        "The Core entrance is opening!"
 * A section ends once the count is full (x/x) and its gate is destroyed, in either order; the last section has no gate and
 * ends when the Core opens. If neither line shows up, the next line with a lower count ends it.
 */
public final class TerminalsClient {
    private static final Pattern PROGRESS = Pattern.compile("^(\\w{1,16}) (activated|completed) a (terminal|lever|device)! \\((\\d+)/(\\d+)\\)$");

    private static TerminalsFeature feature;
    private static ItemStack icon;
    private static Object lastLevel;
    private static int section, done, total;
    private static long sectionStart;
    private static boolean gate, closed;
    private static final List<Long> sectionTimes = new ArrayList<>();
    private static final Map<String, Integer> terminalsBy = new LinkedHashMap<>();

    private TerminalsClient() {}

    public static void register(TerminalsFeature f) {
        feature = f;
        DungeonRun.onChat(TerminalsClient::onChat);
        ClientTickEvents.END_CLIENT_TICK.register(TerminalsClient::tick);
        HudManager.register(new HudWidget("F7 Terminals", f.x, f.y, f.scale, TerminalsClient::visible, TerminalsClient::panel)
                .where(HudWidget.Where.DUNGEONS).when(HudWidget.When.DUNGEON));
    }

    private static void tick(Minecraft mc) {
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            section = done = total = 0;
            sectionStart = 0;
            gate = closed = false;
            sectionTimes.clear();
            terminalsBy.clear();
        }
    }

    private static boolean visible() {
        if (feature == null || !feature.isEnabled() || !DungeonRun.inDungeon()) return false;
        Long core = DungeonRun.phases.get("Core");
        if (core != null) return System.currentTimeMillis() - core < 20_000;
        return section > 0 || DungeonRun.phases.containsKey("Goldor");
    }

    private static void onChat(String s) {
        if (feature == null || !feature.isEnabled()) return;
        long now = System.currentTimeMillis();
        if (s.equals("The gate has been destroyed!")) {
            if (section > 0 && !closed && done >= total) closeSection(now);
            else gate = true;
            if (feature.gateAlert.get()) Alerts.show("Gate destroyed", GREEN, true);
            return;
        }
        if (s.startsWith("The Core entrance is opening")) {
            if (section > 0 && !closed) closeSection(now);
            return;
        }
        Matcher m = PROGRESS.matcher(s);
        if (!m.matches()) return;
        int n = Integer.parseInt(m.group(4)), t = Integer.parseInt(m.group(5));
        if (section == 0 || closed || n < done) {
            // new section
            if (section > 0 && !closed) closeSection(now);
            section++;
            sectionStart = section == 1 ? DungeonRun.phases.getOrDefault("Goldor", now) : sectionStart;
            closed = false;
        }
        done = n;
        total = t;
        if (m.group(3).equals("terminal")) terminalsBy.merge(m.group(1), 1, Integer::sum);
        if (n >= t && gate) closeSection(now);
    }

    private static void closeSection(long now) {
        long took = now - sectionStart;
        sectionTimes.add(took);
        if (feature.sectionChat.get()) Chat.say("Section " + section + " done in §b" + DungeonRun.splitTime(took));
        sectionStart = now;
        closed = true;
        gate = false;
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.COMMAND_BLOCK);
        Panel p = new Panel("Terminals", GOLD, icon);
        if (preview) {
            p.tag("S2", null);
            p.line("Progress", LABEL, "5/8", WHITE, "0:14.2", GOLD);
            p.line("S1", LABEL, "", WHITE, "0:21.7", GRAY);
            p.line("Steve", LABEL, "", WHITE, "3 terms", GRAY);
            return p.build();
        }
        long now = System.currentTimeMillis();
        if (section > 0) p.tag("S" + section, null);
        boolean open = section > 0 && !closed;
        if (section == 0) p.line("Progress", LABEL, "waiting", GRAY, "", WHITE);
        else p.line("Progress", LABEL, done + "/" + total + (gate ? " · gate" : ""), done >= total ? GREEN : WHITE,
                open ? DungeonRun.splitTime(now - sectionStart) : "", GOLD);
        for (int i = 0; i < sectionTimes.size(); i++) p.line("S" + (i + 1), LABEL, "", WHITE, DungeonRun.splitTime(sectionTimes.get(i)), GRAY);
        if (!terminalsBy.isEmpty()) {
            p.divider();
            for (var e : terminalsBy.entrySet()) p.line(e.getKey(), LABEL, "", WHITE, e.getValue() + (e.getValue() == 1 ? " term" : " terms"), GRAY);
        }
        return p.build();
    }
}
