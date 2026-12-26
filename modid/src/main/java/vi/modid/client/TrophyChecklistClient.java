package vi.modid.client;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.fishing.FishingFeature;
import vi.modid.fishing.FishingStats;
import vi.modid.fishing.TrophyChecklistFeature;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;

import java.util.HashMap;
import java.util.Map;

import static vi.modid.hud.Panel.*;

/** Draws the trophy fish checklist from the Fishing Tracker's all-time numbers (every area added up). */
public final class TrophyChecklistClient {
    private static TrophyChecklistFeature feature;
    private static FishingFeature fishing;
    private static ItemStack icon;
    private static HudWidget.Content cached;
    private static long cachedAt;

    private TrophyChecklistClient() {}

    public static void register(TrophyChecklistFeature f, FishingFeature fish) {
        feature = f;
        fishing = fish;
        HudManager.register(new HudWidget("Trophy Fish Checklist", f.x, f.y, f.scale,
                () -> f.isEnabled() && fishing.isEnabled() && FishingClient.visibleNow()
                        && (f.anywhere.get() || SkyBlockLocation.isCrimsonIsle()),
                TrophyChecklistClient::panel)
                // also tagged Anywhere, or "Show Outside The Crimson Isle Too" could never show it; the check above keeps it home
                .where(HudWidget.Where.CRIMSON_ISLE, HudWidget.Where.ANYWHERE).when(HudWidget.When.FISHING));
    }

    /** "Name|TIER" -> count, every area and type added up. See {@link #key} for how names are compared. */
    private static Map<String, Long> counts() {
        Map<String, Long> out = new HashMap<>();
        for (FishingStats s : fishing.tracker().totalAll().values()) {
            if (s.trophies == null) continue;
            s.trophies.forEach((k, v) -> out.merge(key(k.replace('|', ' ')), v, Long::sum));
        }
        return out;
    }

    /** Ignores case, spaces and dashes: chat says "Lavahorse" and "Obfuscated-1". */
    private static String key(String name) { return Text.norm(name).replace(" ", ""); }

    private static HudWidget.Content panel(boolean preview) {
        long now = System.currentTimeMillis();
        if (!preview && cached != null && now - cachedAt < 1000) return cached; // counting once a second is enough
        if (icon == null) icon = new ItemStack(Items.TROPICAL_FISH);
        Map<String, Long> c = preview ? Map.of() : counts();
        Panel p = new Panel("Trophy Fish", GOLD, icon).tag("B / S / G / D", null);
        int complete = 0;
        for (String fish : TrophyChecklistFeature.FISH) {
            long[] n = new long[4];
            int missing = 0;
            for (int t = 0; t < 4; t++) {
                n[t] = c.getOrDefault(key(fish + " " + TrophyChecklistFeature.TIERS.get(t)), 0L);
                if (n[t] == 0) missing++;
            }
            if (missing == 0) complete++;
            if (feature.onlyMissing.get() && missing == 0) continue;
            StringBuilder b = new StringBuilder();
            for (int t = 0; t < 4; t++) b.append(t > 0 ? " / " : "").append(n[t] == 0 ? "-" : Text.count(n[t]));
            int color = missing == 4 ? GRAY : n[3] == 0 ? WHITE : GREEN;
            p.line(fish, missing == 0 ? GREEN : LABEL, "", WHITE, b.toString(), color);
        }
        p.divider();
        p.line("Every tier", LABEL, "", WHITE, complete + "/" + TrophyChecklistFeature.FISH.size(), AQUA);
        HudWidget.Content built = p.build();
        if (!preview) { cached = built; cachedAt = now; }
        return built;
    }
}
