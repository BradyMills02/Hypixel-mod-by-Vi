package vi.modid.client;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.dungeons.DungeonRun;
import vi.modid.dungeons.DungeonSplitsFeature;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;

import java.util.ArrayList;
import java.util.List;

import static vi.modid.hud.Panel.*;

/**
 * Run Splits panel and per-floor stats. Splits are segment times (how long each part took):
 *   Blood Open   run start -> BLOOD DOOR opened
 *   Blood Clear  blood door -> Watcher's "You have proven yourself"
 *   Portal       blood cleared -> first [BOSS] line
 *   Boss         boss entry -> run end   (F7/M7: Maxor, Storm, Terminals, Goldor, Necron, Wither King instead)
 * Best times are only saved when the run really finished (Defeated / EXTRA STATS / Team Score line), and only for
 * parts seen from their start (see DungeonRun.sawStart).
 */
public final class DungeonSplitsClient {
    private static DungeonSplitsFeature feature;
    private static ItemStack icon;
    private static long lastRunEnd;
    private static List<Seg> lastSegs = List.of();
    private static String lastFloor = "";

    /** One split: name, start and end time (end 0 = still running). */
    private record Seg(String name, long from, long to) {
        long length(long now) { return (to > 0 ? to : now) - from; }
    }

    private DungeonSplitsClient() {}

    public static void register(DungeonSplitsFeature f) {
        feature = f;
        DungeonRun.onEnd(DungeonSplitsClient::onRunEnd);
        HudManager.register(new HudWidget("Dungeon Run Splits", f.x, f.y, f.scale,
                DungeonSplitsClient::visible, DungeonSplitsClient::panel)
                .where(HudWidget.Where.DUNGEONS).when(HudWidget.When.DUNGEON));
    }

    private static boolean visible() {
        if (feature == null || !feature.isEnabled()) return false;
        if (DungeonRun.inDungeon()) return true;
        return !feature.hideAfter.get() && lastRunEnd > 0 && System.currentTimeMillis() - lastRunEnd < 300_000;
    }

    /** Segments of the current run, in order. Only parts that have started are listed. */
    private static List<Seg> segments() {
        List<Seg> out = new ArrayList<>();
        long s = DungeonRun.start, blood = DungeonRun.bloodOpen, done = DungeonRun.bloodDone,
                boss = DungeonRun.bossEntry, end = DungeonRun.end;
        if (s == 0) return out;
        out.add(new Seg("Blood Open", s, blood > 0 ? blood : (boss > 0 ? boss : end)));
        if (blood > 0) out.add(new Seg("Blood Clear", blood, done > 0 ? done : (boss > 0 ? boss : end)));
        if (done > 0) out.add(new Seg("Portal", done, boss > 0 ? boss : end));
        if (boss > 0) {
            if (DungeonRun.isFloor7() && !DungeonRun.phases.isEmpty()) {
                String[] names = {"Maxor", "Storm", "Goldor", "Core", "Necron", "Wither King"};
                String[] labels = {"Maxor", "Storm", "Terminals", "Goldor", "Necron", "Wither King"};
                List<long[]> starts = new ArrayList<>();
                List<String> lbl = new ArrayList<>();
                for (int i = 0; i < names.length; i++) {
                    Long t = DungeonRun.phases.get(names[i]);
                    if (t != null) { starts.add(new long[]{t}); lbl.add(labels[i]); }
                }
                // the boss room starts with Maxor even if his first line came a moment later
                if (!starts.isEmpty() && lbl.get(0).equals("Maxor")) starts.get(0)[0] = Math.min(starts.get(0)[0], boss);
                for (int i = 0; i < starts.size(); i++) {
                    long to = i + 1 < starts.size() ? starts.get(i + 1)[0] : end;
                    out.add(new Seg(lbl.get(i), starts.get(i)[0], to));
                }
            } else {
                out.add(new Seg("Boss", boss, end));
            }
        }
        return out;
    }

    private static void onRunEnd() {
        if (feature == null || !feature.isEnabled() || DungeonRun.start == 0) return;
        String floor = DungeonRun.floor.isEmpty() ? "?" : DungeonRun.floor;
        long total = DungeonRun.end - DungeonRun.start;
        if (total <= 0) return;
        List<Seg> segs = segments();
        DungeonSplitsFeature.FloorStats st = feature.stats(floor);
        long prevBest = st.best.getOrDefault("Total", 0L);
        boolean pb = DungeonRun.startSeen && (prevBest == 0 || total < prevBest);
        for (Seg seg : segs) {
            if (seg.to() <= 0 || !DungeonRun.sawStart(seg.from())) continue;
            long len = seg.length(seg.to());
            Long b = st.best.get(seg.name());
            if (len > 0 && (b == null || len < b)) st.best.put(seg.name(), len);
        }
        if (pb) st.best.put("Total", total);
        st.runs++;
        st.totalMs += total;
        if (DungeonRun.teamScore > 0) {
            st.bestScore = Math.max(st.bestScore, DungeonRun.teamScore);
            if (DungeonRun.rank.equals("S+")) st.sPlus++;
            else if (DungeonRun.rank.equals("S")) st.s++;
        }
        feature.save();
        lastRunEnd = System.currentTimeMillis();
        lastSegs = segs;
        lastFloor = floor;
        if (feature.endChat.get()) {
            StringBuilder b = new StringBuilder();
            b.append("§6").append(floor).append("§r done in §b").append(DungeonRun.splitTime(total)).append("§r");
            if (pb && prevBest > 0) b.append(" §a(new best! was ").append(DungeonRun.splitTime(prevBest)).append(")");
            else if (pb) b.append(" §a(first recorded run)");
            else if (!DungeonRun.startSeen) b.append(" §7(start not seen, best time not changed)");
            else b.append(" §7(best ").append(DungeonRun.splitTime(prevBest)).append(")");
            if (DungeonRun.teamScore > 0) b.append(" §r· Score §e").append(DungeonRun.teamScore).append(" ").append(DungeonRun.rank);
            Chat.say(b.toString());
            StringBuilder s = new StringBuilder("§7");
            for (Seg seg : segs) if (seg.to() > 0) s.append(seg.name()).append(" ").append(DungeonRun.splitTime(seg.length(seg.to()))).append("  ");
            if (s.length() > 2) Chat.say(s.toString().trim());
        }
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.WITHER_SKELETON_SKULL);
        long now = System.currentTimeMillis();
        if (preview) {
            Panel p = new Panel("Run Splits", ORANGE, icon).tag("F7", null).tag("6:02", WHITE, null);
            p.line("Blood Open", LABEL, "0:31.2", WHITE, "0:28.0", GREEN);
            p.line("Blood Clear", LABEL, "1:10.4", WHITE, "1:02.9", GREEN);
            p.line("Portal", LABEL, "0:22.0", WHITE, "0:19.5", GREEN);
            p.line("Maxor", LABEL, "0:41.7", GOLD, "", WHITE);
            p.divider();
            p.line("Runs", LABEL, "14", WHITE, "avg 6:40", GRAY);
            return p.build();
        }
        boolean live = DungeonRun.inDungeon();
        List<Seg> segs = live ? segments() : lastSegs;
        String floor = live ? DungeonRun.floor : lastFloor;
        Panel p = new Panel("Run Splits", ORANGE, icon);
        if (!floor.isEmpty()) p.tag(floor, null);
        if (live) p.tag(DungeonRun.start > 0 || DungeonRun.sidebarElapsedMs > 0 ? DungeonRun.clock(DungeonRun.elapsed()) : "waiting", WHITE, null);
        for (Seg seg : segs) {
            boolean running = seg.to() <= 0 && live && DungeonRun.end == 0;
            if (seg.to() <= 0 && !running) continue;
            long len = seg.length(now);
            long best = feature.best(floor, seg.name());
            int col = running ? GOLD : (best > 0 && len <= best ? GREEN : WHITE);
            p.line(seg.name(), LABEL, DungeonRun.splitTime(len), col,
                    feature.showBest.get() && best > 0 ? DungeonRun.splitTime(best) : "", GRAY);
        }
        if (!live && DungeonRun.end == 0 && segs.isEmpty()) return null;
        DungeonSplitsFeature.FloorStats st = floor.isEmpty() ? null : feature.peek(floor);
        if (st != null && st.runs > 0) {
            p.divider();
            long bestTotal = st.best == null ? 0 : st.best.getOrDefault("Total", 0L);
            p.line("Runs", LABEL, String.valueOf(st.runs), WHITE, "avg " + DungeonRun.clock(st.totalMs / st.runs), GRAY);
            if (bestTotal > 0) p.line("Best run", LABEL, "", WHITE, DungeonRun.splitTime(bestTotal), GREEN);
            if (st.sPlus + st.s > 0) p.line("S+ / S", LABEL, st.sPlus + " / " + st.s, WHITE,
                    st.bestScore > 0 ? "best " + st.bestScore : "", GRAY);
        }
        if (p.isEmpty()) p.note(DungeonRun.inDungeon() ? "Waiting for the run to start..." : "", GRAY);
        return p.build();
    }
}
