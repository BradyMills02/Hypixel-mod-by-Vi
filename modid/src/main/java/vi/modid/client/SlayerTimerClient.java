package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.alerts.Alerts;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.Sidebar;
import vi.modid.skyblock.Text;
import vi.modid.slayer.SlayerTimerFeature;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Slayer timing from Hypixel's own text:
 *  - quest start: "SLAYER QUEST STARTED!" in chat;
 *  - boss spawned: the sidebar's slayer section changes to "Slay the boss!";
 *  - kill: "NICE! SLAYER BOSS SLAIN!" or "SLAYER QUEST COMPLETE!" (whichever comes first);
 *  - fail: "SLAYER QUEST FAILED!".
 * The boss name is the sidebar line under "Slayer Quest" (e.g. "Revenant Horror IV").
 * Wording is from memory of the game; the debug toggle logs the real lines.
 */
public final class SlayerTimerClient {
    private static final Pattern STARTED = Pattern.compile("^SLAYER QUEST STARTED!?$");
    private static final Pattern SLAIN = Pattern.compile("^(?:NICE! )?SLAYER BOSS SLAIN!?$|^SLAYER QUEST COMPLETE!?$");
    private static final Pattern FAILED = Pattern.compile("^SLAYER QUEST FAILED!?$");
    private static final Pattern PROGRESS = Pattern.compile("\\d[kKmM]?\\)?\\s*/\\s*\\d");
    private static final long DUPLICATE_MS = 15_000;

    private static SlayerTimerFeature feature;
    private static int ticks;
    private static boolean questActive;
    private static boolean questEnded; // killed or failed: the sidebar may keep showing that quest
    private static long questStart, bossSpawn, lastEnd;
    private static String boss = "", progress = "";
    private static String lastLoggedSidebar = "";
    private static ItemStack icon;

    private SlayerTimerClient() {}

    public static void register(SlayerTimerFeature f) {
        feature = f;
        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (overlay || !feature.isEnabled()) return;
            onChat(Text.strip(message.getString()));
        });
        ClientTickEvents.END_CLIENT_TICK.register(SlayerTimerClient::tick);
        HudManager.register(new HudWidget("Slayer Boss Timer", f.x, f.y, f.scale,
                () -> f.isEnabled() && f.showPanel.get() && (questActive || System.currentTimeMillis() - lastEnd < 120_000), SlayerTimerClient::panel)
                .where(HudWidget.Where.SLAYER).when(HudWidget.When.SLAYER));
    }

    private static void onChat(String s) {
        if (!s.contains("SLAYER")) return;
        long now = System.currentTimeMillis();
        if (feature.debug.get()) SkyHubClient.LOGGER.info("[slayer timer] chat '{}'", s);
        if (STARTED.matcher(s).matches()) {
            questActive = true;
            questEnded = false;
            questStart = now;
            bossSpawn = 0;
            feature.noteQuestStart(now);
        } else if (SLAIN.matcher(s).matches()) {
            if (now - lastEnd < DUPLICATE_MS && !questActive) return; // the second of the two kill lines
            if (bossSpawn > 0) {
                long took = now - bossSpawn;
                String name = boss.isEmpty() ? "Slayer Boss" : boss;
                boolean pb = feature.recordKill(name, took, now);
                if (feature.killChat.get()) Chat.say(name + " killed in §b" + secs(took) + "§r"
                        + (pb ? " §a(new best!)" : feature.best(name) > 0 ? " §7(best " + secs(feature.best(name)) + ")" : ""));
            }
            questActive = false;
            questEnded = true;
            bossSpawn = 0;
            lastEnd = now;
        } else if (FAILED.matcher(s).matches()) {
            feature.recordFail(now);
            questActive = false;
            questEnded = true;
            bossSpawn = 0;
            lastEnd = now;
        }
    }

    private static void tick(Minecraft mc) {
        if (feature == null || !feature.isEnabled() || mc.player == null) return;
        if (++ticks % 5 != 0) return;
        feature.tickClock(System.currentTimeMillis());
        List<String> lines = Sidebar.lines(mc);
        int idx = -1;
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).equalsIgnoreCase("Slayer Quest")) { idx = i; break; }
        long now = System.currentTimeMillis();
        if (idx < 0) {
            // quest gone from the sidebar (cancelled, or claimed) - stop showing it as running
            if (questActive && now - questStart > 10_000) { questActive = false; bossSpawn = 0; }
            questEnded = false;
            return;
        }
        if (now - lastEnd < 10_000) return; // sidebar still shows the finished quest for a moment
        String name = idx + 1 < lines.size() ? lines.get(idx + 1) : "";
        String status = idx + 2 < lines.size() ? lines.get(idx + 2) : "";
        if (questEnded) {
            if (!PROGRESS.matcher(status).find()) return; // still the finished quest
            questEnded = false; // a fresh kill or XP counter: a new quest whose start line we missed
        }
        if (feature.debug.get()) {
            String joined = name + " | " + status;
            if (!joined.equals(lastLoggedSidebar)) { lastLoggedSidebar = joined; SkyHubClient.LOGGER.info("[slayer timer] sidebar {}", joined); }
        }
        if (!name.isEmpty()) boss = name;
        if (!status.equals(progress) || bossSpawn > 0) feature.noteActivity(now);
        progress = status;
        if (!questActive) { questActive = true; questStart = now; } // joined mid-quest
        if (status.toLowerCase(Locale.ROOT).contains("slay the boss") && bossSpawn == 0) {
            bossSpawn = now;
            if (feature.spawnAlert.get()) Alerts.show((boss.isEmpty() ? "Boss" : boss) + " spawned!", RED, true);
        }
    }

    private static String secs(long ms) { return String.format(Locale.ROOT, "%.1fs", ms / 1000.0); }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.ROTTEN_FLESH);
        long now = System.currentTimeMillis();
        Panel p = new Panel("Slayer", RED, icon);
        if (preview) {
            p.line("Revenant Horror IV", WHITE, "", WHITE, "", WHITE);
            p.line("Boss alive", LABEL, "", WHITE, "23.4s", GOLD);
            p.line("Best", LABEL, "", WHITE, "19.8s", GREEN);
            p.line("Kills", LABEL, "12", WHITE, "40/h", AQUA);
            return p.build();
        }
        if (!boss.isEmpty()) p.line(boss, WHITE, "", WHITE, "", WHITE);
        if (bossSpawn > 0) p.line("Boss alive", LABEL, "", WHITE, secs(now - bossSpawn), GOLD);
        else if (questActive) p.line("Spawning", LABEL, "", WHITE, progress.isEmpty() ? Text.duration(now - questStart) : progress, WHITE);
        if (feature.lastKillMs > 0) p.line("Last kill", LABEL, "", WHITE, secs(feature.lastKillMs), WHITE);
        long best = feature.best(boss);
        if (best > 0) p.line("Best", LABEL, "", WHITE, secs(best), GREEN);
        if (feature.kills > 0) {
            p.line("Average", LABEL, "", WHITE, secs(feature.killTimeSum / feature.kills), WHITE);
            p.line("Kills", LABEL, String.valueOf(feature.kills), WHITE, Text.rate(feature.kills, feature.activeMs(), false), AQUA);
        }
        if (feature.fails > 0) p.line("Failed", LABEL, "", WHITE, String.valueOf(feature.fails), RED);
        if (p.isEmpty()) return null;
        return p.build();
    }
}
