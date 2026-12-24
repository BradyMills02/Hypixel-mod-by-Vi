package vi.modid.client;

import vi.modid.lodestone.sacks.PendingCraftOffsets;
import vi.modid.lodestone.sacks.SackMessages;
import vi.modid.core.Features;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.mining.MiningProfitFeature;
import vi.modid.mining.MiningSession;
import vi.modid.mining.SackParser;
import vi.modid.lodestone.HypixelLocation;
import vi.modid.skyblock.SkyBlockLocation;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Minecraft-facing glue for the mining profit tracker: chat hook, tick hook, HUD overlay. */
public final class MiningProfitClient {
    private static final int BG = 0x00000000, TITLE = 0xFF4FC3F7, WHITE = 0xFFFFFFFF,
            GOLD = 0xFFFFD54F, GRAY = 0xFFAAAAAA, RED = 0xFFFF7070;

    private static MiningProfitFeature feature;

    private MiningProfitClient() {}

    private static final PendingCraftOffsets OFFSETS = new PendingCraftOffsets();

    /** The gains worth counting: not the ones made out of items that were already counted. */
    private static List<SackParser.Entry> newItems(String hover) {
        List<SackParser.Entry> changes = SackParser.parseChanges(hover);
        if (changes.isEmpty()) {
            // a message with only removals: gems being compacted report the new tier in a later message
            SackMessages.forEachRemovedItem(hover, (name, amount) -> {
                String next = SackMessages.nextGemTierFor(name);
                if (next != null && amount >= SackMessages.gemTierRatio()) {
                    OFFSETS.record(next, amount / SackMessages.gemTierRatio());
                }
            });
            return changes;
        }
        List<SackParser.Entry> out = new java.util.ArrayList<>();
        for (SackParser.Entry e : changes) {
            if (e.amount() < 0) {
                out.add(e);
                continue;
            }
            long net = OFFSETS.consume(SackMessages.normalizeName(e.name().replaceAll("\\s*\\(.*\\)\\s*$", "")), e.amount());
            if (net > 0) out.add(new SackParser.Entry(e.name(), net));
        }
        return out;
    }

    private record Row(String left, String right, int leftColor, int rightColor) {}

    public static void register(MiningProfitFeature f) {
        feature = f;

        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (overlay || !feature.isEnabled()) return;
            if (!message.getString().trim().startsWith("[Sacks]")) {
                SackMessages.ifSupercraftMessage(message.getString().trim(), OFFSETS::record);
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
            feature.onSackItems(newItems(hover));
        });

        ClientTickEvents.END_CLIENT_TICK.register(mc -> feature.tick(onMiningIsland()));

        HudManager.register(new HudWidget("Mining Profit", f.hudX, f.hudY, f.hudScale,
                () -> f.isEnabled() && f.showPanel.get(), MiningProfitClient::content)
                .where(HudWidget.Where.MINING).when(HudWidget.When.MINING));
    }

    /** The tab list's area, else Hypixel's own location. When neither is known it isn't a mining island: nothing is counted. */
    private static boolean onMiningIsland() {
        String island = SkyBlockLocation.island();
        if (island.isEmpty()) island = HypixelLocation.currentMap();
        return island != null && HudWidget.Where.MINING.covers(island);
    }

    private static String findHoverText(Component c) {
        if (c.getStyle().getHoverEvent() instanceof HoverEvent.ShowText st) return st.value().getString();
        for (Component sibling : c.getSiblings()) {
            String r = findHoverText(sibling);
            if (r != null) return r;
        }
        return null;
    }

    private static HudWidget.Content content(boolean preview) {
        Minecraft mc = Minecraft.getInstance();
        List<Row> rows = new ArrayList<>();
        MiningSession.Snapshot s = feature.snapshot();
        rows.add(new Row("Mining Profit", s.paused() ? "Paused" : "", TITLE, GRAY));

        if (preview && !s.started()) {
            rows.add(new Row("Profit", "1.25M", WHITE, GOLD));
            rows.add(new Row("Profit/hr", "2.50M/h", WHITE, GOLD));
            rows.add(new Row("Time", "0:30:00", WHITE, GRAY));
            rows.add(new Row("12x Flawless Ruby Gemstone", "480K", WHITE, GOLD));
        } else if (!s.started()) {
            rows.add(new Row("Waiting for sack items...", "", GRAY, GRAY));
            if (!feature.pricesLoaded()) rows.add(new Row(feature.priceStatus(), "", RED, GRAY));
        } else {
            rows.add(new Row("Profit", coins(s.total()), WHITE, GOLD));
            rows.add(new Row("Profit/hr", coins(s.perHour()) + "/h", WHITE, GOLD));
            rows.add(new Row("Time", duration(s.activeMs()), WHITE, GRAY));
            if (!feature.pricesLoaded()) rows.add(new Row(feature.priceStatus(), "", RED, GRAY));
            int max = (int) Math.round(feature.maxLines.get());
            for (int i = 0; i < s.lines().size() && i < max; i++) {
                MiningSession.Line l = s.lines().get(i);
                rows.add(new Row(String.format(Locale.ROOT, "%,dx %s", l.count(), l.name()),
                        l.priced() ? coins(l.value()) : "n/a", WHITE, l.priced() ? GOLD : RED));
            }
            if (s.lines().size() > max) rows.add(new Row("+" + (s.lines().size() - max) + " more", "", GRAY, GRAY));
        }

        int pad = 4, gap = 12, lineH = mc.font.lineHeight + 2;
        int w = 0;
        for (Row r : rows) w = Math.max(w, mc.font.width(r.left()) + (r.right().isEmpty() ? 0 : gap + mc.font.width(r.right())));
        final int width = w + pad * 2, height = rows.size() * lineH + pad * 2 - 2;

        return new HudWidget.Content() {
            public int width() { return width; }
            public int height() { return height; }
            public void draw(GuiGraphicsExtractor g) {
                g.fill(0, 0, width, height, BG);
                int ty = pad;
                for (Row r : rows) {
                    g.text(mc.font, r.left(), pad, ty, r.leftColor());
                    if (!r.right().isEmpty()) g.text(mc.font, r.right(), width - pad - mc.font.width(r.right()), ty, r.rightColor());
                    ty += lineH;
                }
            }
        };
    }

    private static String coins(double v) {
        double a = Math.abs(v);
        if (a >= 1e9) return String.format(Locale.ROOT, "%.2fB", v / 1e9);
        if (a >= 1e6) return String.format(Locale.ROOT, "%.2fM", v / 1e6);
        if (a >= 1e3) return String.format(Locale.ROOT, "%.1fK", v / 1e3);
        return String.valueOf(Math.round(v));
    }

    private static String duration(long ms) {
        long s = ms / 1000, h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) : String.format(Locale.ROOT, "%d:%02d", m, sec);
    }
}
