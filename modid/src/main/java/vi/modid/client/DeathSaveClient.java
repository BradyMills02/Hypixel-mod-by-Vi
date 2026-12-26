package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.alerts.Alerts;
import vi.modid.dungeons.DeathSaveFeature;
import vi.modid.dungeons.DungeonRun;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.Text;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Death-save cooldowns, started by Hypixel's own lines (wording from memory; Dungeon Debug Log writes the real ones):
 *   "Your Bonzo's Mask saved your life!"   (a ⚚ before the name = the fragged mask, shorter cooldown)
 *   "Second Wind Activated! Your Spirit Mask saved your life!"
 *   "Your Phoenix Pet saved you from certain death!"
 */
public final class DeathSaveClient {
    private static final Pattern BONZO = Pattern.compile("^Your (⚚ )?Bonzo's Mask saved your life!?$");
    private static final Pattern SPIRIT = Pattern.compile("^(?:Second Wind Activated! )?Your (⚚ )?Spirit Mask saved your life!?$");
    private static final Pattern PHOENIX = Pattern.compile("^Your Phoenix Pet saved you from certain death!?$");

    private static DeathSaveFeature feature;
    private static ItemStack icon;
    /** name -> epoch ms when ready again */
    private static final Map<String, Long> readyAt = new LinkedHashMap<>();
    private static final Map<String, Long> justReady = new LinkedHashMap<>();

    private DeathSaveClient() {}

    public static void register(DeathSaveFeature f) {
        feature = f;
        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (!overlay && feature.isEnabled()) onChat(DungeonRun.clean(Text.strip(message.getString())));
        });
        ClientTickEvents.END_CLIENT_TICK.register(DeathSaveClient::tick);
        HudManager.register(new HudWidget("Death-Save Timers", f.x, f.y, f.scale, DeathSaveClient::visible, DeathSaveClient::panel)
                .where(HudWidget.Where.DUNGEONS, HudWidget.Where.ANYWHERE).when(HudWidget.When.POPUP));
    }

    private static boolean visible() {
        if (feature == null || !feature.isEnabled()) return false;
        if (readyAt.isEmpty() && justReady.isEmpty()) return false;
        return feature.everywhere.get() || DungeonRun.inDungeon();
    }

    private static void onChat(String s) {
        if (!s.contains("saved you")) return;
        Matcher m;
        long now = System.currentTimeMillis();
        String name = null;
        double cd = 0;
        if ((m = BONZO.matcher(s)).matches()) {
            boolean star = m.group(1) != null;
            name = star ? "⚚ Bonzo's Mask" : "Bonzo's Mask";
            cd = star ? feature.bonzoStarCd.get() : feature.bonzoCd.get();
        } else if (SPIRIT.matcher(s).matches()) {
            name = "Spirit Mask";
            cd = feature.spiritCd.get();
        } else if (PHOENIX.matcher(s).matches()) {
            name = "Phoenix";
            cd = feature.phoenixCd.get();
        }
        if (name == null) {
            // REMOVE AT FIRST RELEASE: the TestMode branch (keep the debug line)
            if (DungeonRun.inDungeon() && vi.modid.core.TestMode.on()) SkyHubClient.LOGGER.info("[dungeon] death-save not matched '{}'", s);
            else if (DungeonRun.inDungeon()) SkyHubClient.LOGGER.debug("[dungeon] death-save not matched '{}'", s);
            return;
        }
        readyAt.put(name, now + (long) (cd * 1000));
        justReady.remove(name);
        if (feature.procAlert.get()) Alerts.show(name + " saved you!", GOLD, true);
    }

    private static void tick(Minecraft mc) {
        if (feature == null || !feature.isEnabled()) return;
        long now = System.currentTimeMillis();
        var it = readyAt.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            if (now >= e.getValue()) {
                it.remove();
                justReady.put(e.getKey(), now);
                if (feature.readyAlert.get() && (feature.everywhere.get() || DungeonRun.inDungeon()))
                    Alerts.show(e.getKey() + " ready", GREEN, true);
            }
        }
        justReady.values().removeIf(t -> now - t > 5000);
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.TOTEM_OF_UNDYING);
        Panel p = new Panel("Death-Save", GOLD, icon);
        if (preview) {
            p.line("Bonzo's Mask", LABEL, "", WHITE, "2:41", RED);
            p.line("Spirit Mask", LABEL, "", WHITE, "Ready", GREEN);
            return p.build();
        }
        long now = System.currentTimeMillis();
        for (var e : readyAt.entrySet()) {
            long left = (e.getValue() - now) / 1000;
            p.line(e.getKey(), LABEL, "", WHITE, String.format(Locale.ROOT, "%d:%02d", left / 60, left % 60), RED);
        }
        for (String n : justReady.keySet()) p.line(n, LABEL, "", WHITE, "Ready", GREEN);
        return p.isEmpty() ? null : p.build();
    }
}
