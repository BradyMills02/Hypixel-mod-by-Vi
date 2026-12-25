package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.alerts.Alerts;
import vi.modid.core.ConfigManager;
import vi.modid.diana.SkyBlockTime;
import vi.modid.dungeons.DungeonInfoFeature;
import vi.modid.dungeons.DungeonRun;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;

import java.util.Locale;
import java.util.Map;

import static vi.modid.hud.Panel.*;

/**
 * Run Info panel. The score is an ESTIMATE from the usual community formula (Hypixel doesn't show it until the end):
 *   Skill   = 20 + 80 x cleared% - 10 per failed/unfinished puzzle - 2 per death   (20..100)
 *   Explore = 60 x cleared% + 40 x (secrets% / secrets% needed for the floor)     (0..100)
 *   Speed   = assumed 100 (only drops on very slow runs)
 *   Bonus   = crypts (max 5) + 2 for the Mimic on F6/F7/M6/M7 (from party chat) + 1 each for a Prince and a Bat
 *             + 10 with Paul's EZPZ (switched off when his term ends)
 * "cleared" counts the blood and boss rooms ahead of time.
 */
public final class DungeonInfoClient {
    private static DungeonInfoFeature feature;
    private static ItemStack icon;
    private static boolean alerted;
    private static Object lastLevel;

    private DungeonInfoClient() {}

    public static void register(DungeonInfoFeature f) {
        feature = f;
        ClientTickEvents.END_CLIENT_TICK.register(DungeonInfoClient::tick);
        HudManager.register(new HudWidget("Dungeon Run Info", f.x, f.y, f.scale,
                () -> f.isEnabled() && DungeonRun.inDungeon(), DungeonInfoClient::panel)
                .where(HudWidget.Where.DUNGEONS).when(HudWidget.When.DUNGEON));
    }

    private static void tick(Minecraft mc) {
        if (mc.level != lastLevel) { lastLevel = mc.level; alerted = false; }
        if (feature != null) checkPaul(mc);
        if (feature == null || !feature.isEnabled() || !feature.scoreAlert.get() || alerted) return;
        if (!DungeonRun.inDungeon() || !DungeonRun.running() || DungeonRun.clearedPct < 0) return;
        if (estimate() >= 300) {
            alerted = true;
            Alerts.show("300 score reached (est.)", GREEN, true);
        }
    }

    /** Paul's perk only lasts his term: remember the term it was switched on in and switch it off after that. */
    private static void checkPaul(Minecraft mc) {
        if (!feature.paul.get().equals("On")) {
            feature.paulTerm.set(0.0);
            return;
        }
        long now = System.currentTimeMillis();
        int term = (int) Math.round(feature.paulTerm.get());
        if (term == 0) {
            feature.paulTerm.set((double) SkyBlockTime.electionYear(now));
            ConfigManager.save();
        } else if (now >= SkyBlockTime.termEndMs(term) && mc.player != null) {
            feature.paul.set("Off");
            feature.paulTerm.set(0.0);
            ConfigManager.save();
            Chat.say("Paul's term is over, so his +10 score has been switched off.");
        }
    }

    public static boolean mimicCounts() {
        String f = DungeonRun.floor;
        return f.equals("F6") || f.equals("F7") || f.equals("M6") || f.equals("M7");
    }

    public static int skill() {
        double cleared = DungeonRun.clearedForScore();
        int v = (int) Math.floor(20 + 80 * cleared) - 10 * (DungeonRun.puzzlesFailed + DungeonRun.puzzlesOpen)
                - 2 * Math.max(0, DungeonRun.deaths);
        return Math.max(20, Math.min(100, v));
    }

    public static int explore() {
        double cleared = DungeonRun.clearedForScore();
        double secrets = Math.max(0, DungeonRun.secretsPct) / DungeonRun.requiredSecretsPct();
        int v = (int) Math.floor(60 * cleared) + (int) Math.floor(40 * Math.min(1, secrets));
        return Math.max(0, Math.min(100, v));
    }

    public static int bonus() {
        int b = Math.min(5, Math.max(0, DungeonRun.crypts));
        if (DungeonRun.mimicDead && mimicCounts()) b += 2;
        if (DungeonRun.princeDead) b += 1;
        if (DungeonRun.batDead) b += 1;
        if (feature != null && feature.paul.get().equals("On")) b += 10;
        return b;
    }

    public static int estimate() { return skill() + explore() + 100 + bonus(); }

    private static String rankFor(int score) {
        if (score >= 300) return "S+";
        if (score >= 270) return "S";
        if (score >= 230) return "A";
        if (score >= 160) return "B";
        return score >= 100 ? "C" : "D";
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.CHEST);
        if (preview) {
            Panel p = new Panel("Run Info", AQUA, icon).tag("F7", null);
            p.line("Secrets", LABEL, "62.5%", WHITE, "of 100%", GRAY);
            p.line("Crypts", LABEL, "3/5", RED, "", WHITE);
            p.line("Deaths", LABEL, "1", WHITE, "Puzzles 2/3", WHITE);
            p.line("Cleared", LABEL, "78%", WHITE, "", WHITE);
            p.line("Score (est.)", LABEL, "287", GOLD, "S", GOLD);
            return p.build();
        }
        Panel p = new Panel("Run Info", AQUA, icon);
        if (!DungeonRun.floor.isEmpty()) p.tag(DungeonRun.floor, null);
        if (DungeonRun.secretsPct >= 0) {
            double req = DungeonRun.requiredSecretsPct();
            p.line("Secrets", LABEL, String.format(Locale.ROOT, "%.1f%%", DungeonRun.secretsPct),
                    DungeonRun.secretsPct >= req ? GREEN : WHITE, "of " + (int) req + "%", GRAY);
        }
        if (DungeonRun.crypts >= 0) p.line("Crypts", LABEL, Math.min(DungeonRun.crypts, 99) + "/5",
                DungeonRun.crypts >= 5 ? GREEN : RED, "", WHITE);
        if (DungeonRun.deaths >= 0 || DungeonRun.puzzles >= 0) {
            String puz = "";
            if (DungeonRun.puzzles >= 0) {
                int done = Math.max(0, DungeonRun.puzzles - DungeonRun.puzzlesFailed - DungeonRun.puzzlesOpen);
                puz = "Puzzles " + done + "/" + DungeonRun.puzzles + (DungeonRun.puzzlesFailed > 0 ? " (" + DungeonRun.puzzlesFailed + " failed)" : "");
            }
            p.line("Deaths", LABEL, DungeonRun.deaths >= 0 ? String.valueOf(DungeonRun.deaths) : "-",
                    DungeonRun.deaths > 0 ? RED : WHITE, puz, DungeonRun.puzzlesFailed > 0 ? RED : WHITE);
        }
        if (DungeonRun.clearedPct >= 0) p.line("Cleared", LABEL, DungeonRun.clearedPct + "%", WHITE,
                DungeonRun.mimicDead ? "Mimic dead" : "", GREEN);
        if (feature.score.get() && DungeonRun.clearedPct >= 0) {
            int sc = DungeonRun.teamScore > 0 ? DungeonRun.teamScore : estimate();
            String r = DungeonRun.teamScore > 0 ? DungeonRun.rank : rankFor(sc);
            p.line(DungeonRun.teamScore > 0 ? "Score" : "Score (est.)", LABEL, String.valueOf(sc),
                    sc >= 300 ? GREEN : sc >= 270 ? GOLD : WHITE, r, sc >= 300 ? GREEN : GOLD);
        }
        if (feature.party.get() && !DungeonRun.party.isEmpty()) {
            p.divider();
            for (DungeonRun.Member m : DungeonRun.party.values()) {
                p.line(m.name, m.dead ? RED : WHITE, m.cls.isEmpty() ? "?" : m.cls + (m.level.isEmpty() ? "" : " " + m.level),
                        classColor(m.cls), m.dead ? "DEAD" : "", RED);
            }
        }
        if (feature.blessingsShown.get() && !DungeonRun.blessings.isEmpty()) {
            p.divider();
            StringBuilder b = new StringBuilder();
            for (Map.Entry<String, Integer> e : DungeonRun.blessings.entrySet()) {
                if (!b.isEmpty()) b.append("  ");
                b.append(e.getKey()).append(" ").append(e.getValue());
            }
            p.note("Blessings: " + b, PURPLE);
        }
        if (p.isEmpty()) p.note("Waiting for the tab list...", GRAY);
        return p.build();
    }

    public static int classColor(String cls) {
        return switch (cls) {
            case "Archer" -> 0xFFFF5555;
            case "Berserk" -> 0xFFFFAA00;
            case "Healer" -> 0xFFFF55FF;
            case "Mage" -> 0xFF55FFFF;
            case "Tank" -> 0xFF55FF55;
            default -> GRAY;
        };
    }
}
