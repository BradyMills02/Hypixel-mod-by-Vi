package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.alerts.Alerts;
import vi.modid.fishing.BaitWarningFeature;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.ItemFeed;
import vi.modid.skyblock.Text;

import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Counts the bait in your inventory once a second while you're fishing (bobber out in the last 30 seconds). Bait items
 * either stack ("Fish Bait") or carry "Bait Remaining: N" in their lore (bait bags / the bait slot). Warns once each
 * time you drop to "low" and again at "none".
 */
public final class BaitWarningClient {
    private static final Pattern BAIT_LEFT = Pattern.compile("^Bait Remaining: ([\\d,]+)");
    private static final long FISHING_MS = 30_000;

    private static BaitWarningFeature feature;
    private static int ticks;
    private static long lastHook;
    private static long total = -1;
    private static final Map<String, Long> byName = new TreeMap<>();
    private static int warnedLevel; // 0 = fine, 1 = warned low, 2 = warned none
    private static ItemStack icon;

    private BaitWarningClient() {}

    public static void register(BaitWarningFeature f) {
        feature = f;
        ClientTickEvents.END_CLIENT_TICK.register(BaitWarningClient::tick);
        HudManager.register(new HudWidget("Bait Left", f.x, f.y, f.scale,
                () -> f.isEnabled() && f.panel.get() && fishing() && total >= 0, BaitWarningClient::panel)
                .where(HudWidget.Where.ANYWHERE).when(HudWidget.When.FISHING));
    }

    private static boolean fishing() { return System.currentTimeMillis() - lastHook < FISHING_MS; }

    private static void tick(Minecraft mc) {
        if (feature == null || !feature.isEnabled() || mc.player == null) { total = -1; return; }
        if (mc.player.fishing != null && FishingClient.isRod(mc.player.getMainHandItem())) lastHook = System.currentTimeMillis();
        if (++ticks % 20 != 0 || !fishing() || mc.gui.screen() != null) return;

        byName.clear();
        long sum = 0;
        Inventory inv = mc.player.getInventory();
        for (int i = 0; i < Inventory.INVENTORY_SIZE && i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || !ItemFeed.isBait(s)) continue;
            long left = s.getCount();
            for (String l : Text.lore(s)) {
                Matcher m = BAIT_LEFT.matcher(l);
                if (m.find()) { left = Text.amount(m.group(1)); break; }
            }
            byName.merge(Text.name(s), left, Long::sum);
            sum += left;
        }
        total = sum;

        int level = sum == 0 ? 2 : sum <= feature.lowAt.get() ? 1 : 0;
        if (level == 2 && !feature.warnNone.get()) level = 1; // no separate "none" alert wanted
        if (level > warnedLevel) {
            String msg = level == 2 ? "No bait left!" : "Low bait: " + sum + " left";
            if (feature.screen.get()) Alerts.show(msg, level == 2 ? RED : ORANGE, false);
            if (feature.sound.get()) Alerts.ding(0.6f);
            Chat.say((level == 2 ? "§c" : "§6") + msg);
        }
        warnedLevel = level;
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.COD);
        Panel p = new Panel("Bait", BLUE, icon);
        if (preview) {
            p.line("Whale Bait", LABEL, "", WHITE, "12", ORANGE);
            return p.build();
        }
        if (byName.isEmpty()) {
            p.line("No bait", RED, "", WHITE, "0", RED);
        } else {
            for (var e : byName.entrySet()) {
                int c = total <= feature.lowAt.get() ? ORANGE : WHITE;
                p.line(e.getKey(), LABEL, "", WHITE, Text.count(e.getValue()), c);
            }
        }
        return p.build();
    }
}
