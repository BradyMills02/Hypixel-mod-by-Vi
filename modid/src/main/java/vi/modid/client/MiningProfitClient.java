package vi.modid.client;

import vi.modid.lodestone.sacks.SackLedger;
import vi.modid.lodestone.sacks.SackMessages;
import vi.modid.core.Features;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.mining.MiningProfitFeature;
import vi.modid.mining.MiningSession;
import vi.modid.lodestone.HypixelLocation;
import vi.modid.skyblock.SkyBlockLocation;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.hud.Panel;
import vi.modid.skyblock.Text;
import vi.modid.tracker.TrackerUi;

import static vi.modid.hud.Panel.*;

/** Minecraft-facing glue for the mining profit tracker: chat hook, tick hook, HUD overlay. */
public final class MiningProfitClient {
    private static MiningProfitFeature feature;

    private MiningProfitClient() {}

    private static final SackLedger LEDGER = new SackLedger(false);

    private static ItemStack icon;

    public static void register(MiningProfitFeature f) {
        feature = f;

        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (overlay || !feature.isEnabled()) return;
            if (!message.getString().trim().startsWith("[Sacks]")) {
                SackMessages.ifSupercraftMessage(message.getString().trim(), LEDGER::crafted);
                return;
            }
            String hover = vi.modid.skyblock.Text.allHoverText(message);
            if (feature.debug.get()) SkyHubClient.LOGGER.info("[Sacks] message: '{}' hover: '{}'", message.getString(), hover);
            if (hover == null) return;
            if (!onMiningIsland()) {
                if (feature.debug.get()) SkyHubClient.LOGGER.info("[Sacks] skipped: not on a mining island (tab list '{}', Hypixel location '{}')",
                        SkyBlockLocation.island(), HypixelLocation.currentMap());
                return;
            }
            // Diana loot (Enchanted Gold, Griffin Feathers...) goes to the Diana tracker, not mining profit.
            if (Features.DIANA != null && Features.DIANA.diggingInHub()) {
                if (feature.debug.get()) SkyHubClient.LOGGER.info("[Sacks] skipped: digging Diana in the Hub");
                return;
            }
            // Fishing / foraging loot goes to those trackers, not mining profit.
            if ((Features.FISHING != null && Features.FISHING.active()) || (Features.FORAGING != null && Features.FORAGING.active())) {
                if (feature.debug.get()) SkyHubClient.LOGGER.info("[Sacks] skipped: fishing or foraging");
                return;
            }
            if (vi.modid.skyblock.ItemFeed.sackMenuRecently()) return; // items put into sacks from their menu aren't mined
            feature.onSackItems(LEDGER.read(hover));
        });

        ClientTickEvents.END_CLIENT_TICK.register(mc -> feature.tick(onMiningIsland()));

        HudManager.register(new HudWidget("Mining Profit", f.hudX, f.hudY, f.hudScale,
                () -> f.isEnabled() && f.showPanel.get(), MiningProfitClient::content).interactive()
                .where(HudWidget.Where.MINING).when(HudWidget.When.MINING));
    }

    /** The tab list's area, else Hypixel's own location. When neither is known it isn't a mining island: nothing is counted. */
    private static boolean onMiningIsland() {
        String island = SkyBlockLocation.island();
        if (island.isEmpty()) island = HypixelLocation.currentMap();
        return island != null && HudWidget.Where.MINING.covers(island);
    }

    private static HudWidget.Content content(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.DIAMOND_PICKAXE);
        MiningSession.Snapshot s = feature.snapshot();
        Panel p = new Panel("Mining Profit", BLUE, icon);

        if (preview && !s.started()) {
            p.line("Flawless Ruby Gemstone", WHITE, "x12", AQUA, "480K", GOLD);
            p.divider();
            p.line("Profit", LABEL, "1.25M", GREEN, "2.50M/h", AQUA);
            p.line("Time", LABEL, "30m 0s", WHITE, "", GRAY);
        } else if (!s.started()) {
            p.note("Waiting for sack items...", GRAY);
            for (String line : SackMessages.SETTING_NEEDED) p.note(line, GRAY);
            if (!feature.pricesLoaded()) p.note(feature.priceStatus(), RED);
        } else {
            int max = (int) Math.round(feature.maxLines.get());
            for (int i = 0; i < s.lines().size() && i < max; i++) {
                MiningSession.Line l = s.lines().get(i);
                p.line(l.name(), WHITE, "x" + Text.count(l.count()), AQUA,
                        l.priced() ? Text.coins(l.value()) : "n/a", l.priced() ? GOLD : RED);
            }
            if (s.lines().size() > max) p.note("+" + (s.lines().size() - max) + " more", GRAY);
            p.divider();
            p.line("Profit", LABEL, Text.coins(s.total()), GREEN, Text.rate(s.total(), s.activeMs(), true), AQUA);
            p.line("Time", LABEL, Text.duration(s.activeMs()), WHITE, s.paused() ? "Paused" : "", GRAY);
            if (!feature.pricesLoaded()) p.note(feature.priceStatus(), RED);
        }
        return TrackerUi.footer(p, feature.view, feature.resetArm, feature::resetSession).build();
    }
}
