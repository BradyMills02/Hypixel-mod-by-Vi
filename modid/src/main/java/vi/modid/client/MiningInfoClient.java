package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.mining.MiningInfoFeature;
import vi.modid.skyblock.TabList;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Reads the tab list once a second. Commissions: "Commissions:" then lines like "Goblin Slayer: 45%" / "...: DONE".
 * Powder: "Powders:" (or "Powder:") then "Mithril: 1,234,567". Powder per hour counts only time when powder went up
 * in the last few minutes, and a drop (spending powder on HotM) is never counted as negative gain.
 */
public final class MiningInfoClient {
    private static final Pattern LINE = Pattern.compile("^(.+?):\\s*(.+)$");

    private static MiningInfoFeature feature;
    private static int ticks;
    private static List<String[]> comms = new ArrayList<>();
    private static final Map<String, Long> powderNow = new LinkedHashMap<>();
    private static final Map<String, Long> powderLast = new LinkedHashMap<>();
    private static final Map<String, Long> gained = new LinkedHashMap<>();
    private static long activeMs, lastGain, lastTick;
    private static String lastLog = "";
    private static ItemStack icon;

    private MiningInfoClient() {}

    public static void register(MiningInfoFeature f) {
        feature = f;
        ClientTickEvents.END_CLIENT_TICK.register(MiningInfoClient::tick);
        HudManager.register(new HudWidget("Commissions & Powder", f.x, f.y, f.scale,
                () -> f.isEnabled() && (!comms.isEmpty() || !powderNow.isEmpty()), MiningInfoClient::panel)
                .where(HudWidget.Where.MINING).when(HudWidget.When.ALWAYS));
    }

    private static void tick(Minecraft mc) {
        if (feature == null || !feature.isEnabled() || mc.player == null) return;
        if (feature.resetRequested) { feature.resetRequested = false; gained.clear(); powderLast.clear(); activeMs = 0; }
        if (++ticks % 20 != 0) return;
        long now = System.currentTimeMillis();
        List<String> tab = TabList.lines(mc);

        List<String[]> c = new ArrayList<>();
        for (String l : TabList.section(tab, "Commissions", 6)) {
            Matcher m = LINE.matcher(l);
            if (m.matches()) c.add(new String[]{m.group(1).trim(), m.group(2).trim()});
        }
        comms = c;

        List<String> pow = TabList.section(tab, "Powders", 4);
        if (pow.isEmpty()) pow = TabList.section(tab, "Powder", 4);
        powderNow.clear();
        for (String l : pow) {
            Matcher m = LINE.matcher(l);
            if (!m.matches()) continue;
            long v = Text.amount(m.group(2).replaceAll("[^\\d,.kKmM]", ""));
            powderNow.put(m.group(1).trim(), v);
        }
        boolean up = false;
        for (var e : powderNow.entrySet()) {
            Long before = powderLast.get(e.getKey());
            if (before != null && e.getValue() > before && e.getValue() - before < 100_000) {
                gained.merge(e.getKey(), e.getValue() - before, Long::sum);
                up = true;
            }
            powderLast.put(e.getKey(), e.getValue());
        }
        if (up) lastGain = now;
        long pause = (long) (feature.pauseAfter.get() * 60_000);
        if (lastTick > 0 && now - lastGain < pause) activeMs += now - lastTick;
        lastTick = now;

        if (feature.debug.get()) {
            String s = "comms=" + TabList.section(tab, "Commissions", 6) + " powder=" + pow;
            if (!s.equals(lastLog)) { lastLog = s; SkyHubClient.LOGGER.info("[mining info] {}", s); }
        }
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.IRON_PICKAXE);
        Panel p = new Panel("Commissions & Powder", AQUA, icon);
        if (preview) {
            p.line("Goblin Slayer", LABEL, "", WHITE, "45%", WHITE);
            p.line("Mithril Miner", LABEL, "", WHITE, "DONE", GREEN);
            p.divider();
            p.line("Mithril", LABEL, "+12,345", GREEN, "8.1K/h", AQUA);
            return p.build();
        }
        if (feature.commissions.get()) {
            for (String[] c : comms) {
                boolean done = c[1].equalsIgnoreCase("DONE");
                p.line(c[0], LABEL, "", WHITE, c[1], done ? GREEN : WHITE);
            }
        }
        if (feature.powder.get() && !powderNow.isEmpty()) {
            p.divider();
            for (var e : powderNow.entrySet()) {
                long g = gained.getOrDefault(e.getKey(), 0L);
                p.row(new int[]{LABEL, WHITE, GREEN, AQUA}, e.getKey(), Text.count(e.getValue()),
                        g > 0 ? "+" + Text.count(g) : "", g > 0 ? Text.rate(g, activeMs, false) : "");
            }
        }
        if (p.isEmpty()) return null;
        return p.build();
    }
}
