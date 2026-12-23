package vi.modid.client;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.dungeons.DeathTrackerFeature;
import vi.modid.dungeons.DungeonRun;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static vi.modid.hud.Panel.*;

/**
 * Death Tracker panel. Counts come from DungeonRun, which reads lines like
 *   "☠ Name was killed by Withermancer and became a ghost."  /  "☠ You were killed by ..."  /  "☠ Name fell into the void and became a ghost."
 * Most deaths first; ties keep the order people first died in.
 */
public final class DeathTrackerClient {
    private static DeathTrackerFeature feature;
    private static ItemStack icon;

    private DeathTrackerClient() {}

    public static void register(DeathTrackerFeature f) {
        feature = f;
        DungeonRun.onEnd(DeathTrackerClient::onRunEnd);
        HudManager.register(new HudWidget("Dungeon Death Tracker", f.x, f.y, f.scale,
                () -> f.isEnabled() && f.showPanel.get() && DungeonRun.inDungeon() && (f.alwaysShow.get() || !DungeonRun.deathsBy.isEmpty()),
                DeathTrackerClient::panel)
                .where(HudWidget.Where.DUNGEONS).when(HudWidget.When.DUNGEON));
    }

    private static List<Map.Entry<String, Integer>> sorted() {
        List<Map.Entry<String, Integer>> list = new ArrayList<>(DungeonRun.deathsBy.entrySet());
        list.sort((a, b) -> b.getValue() - a.getValue()); // stable sort keeps first-death order on ties
        return list;
    }

    private static int total() {
        int t = 0;
        for (int v : DungeonRun.deathsBy.values()) t += v;
        return t;
    }

    private static void onRunEnd() {
        if (feature == null || !feature.isEnabled() || !feature.endChat.get()) return;
        if (DungeonRun.deathsBy.isEmpty()) { Chat.say("§aNo deaths this run!"); return; }
        StringBuilder b = new StringBuilder("§cDeaths (" + total() + "): ");
        boolean first = true;
        for (var e : sorted()) {
            if (!first) b.append("§7, ");
            first = false;
            b.append("§f").append(e.getKey()).append(" §c").append(e.getValue()).append("x");
        }
        Chat.say(b.toString());
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.SKELETON_SKULL);
        Panel p = new Panel("Deaths", RED, icon);
        if (preview) {
            p.tag("4", WHITE, null);
            p.line("Steve", WHITE, "2x", RED, "Withermancer", GRAY);
            p.line("Alex", WHITE, "1x", RED, "fell into the void", GRAY);
            p.line("Notch", WHITE, "1x", RED, "Lost Adventurer", GRAY);
            return p.build();
        }
        p.tag(String.valueOf(total()), WHITE, null);
        for (var e : sorted()) {
            String cause = feature.cause.get() ? DungeonRun.deathCause.getOrDefault(e.getKey(), "") : "";
            if (cause.length() > 28) cause = cause.substring(0, 27) + "…";
            p.line(e.getKey(), WHITE, e.getValue() + "x", RED, cause, GRAY);
        }
        if (p.isEmpty()) p.note("No deaths yet", GREEN);
        return p.build();
    }
}
