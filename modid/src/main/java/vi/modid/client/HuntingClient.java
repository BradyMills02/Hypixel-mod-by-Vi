package vi.modid.client;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import vi.modid.chocolate.ChocolateShopFeature;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hunting.HuntingTrackerFeature;
import vi.modid.hunting.ShardData;
import vi.modid.hunting.ShardMenuReader;
import vi.modid.hunting.ShardOwnership;
import vi.modid.hunting.ShardPlannerFeature;
import vi.modid.hunting.ShardRarity;
import vi.modid.hunting.ShardSyphonWatcher;
import vi.modid.mining.BazaarPrices;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Minecraft-facing glue for the Hunting tab: menu reading, shard chat, tracker HUD, shard tooltips, /vishards. */
public final class HuntingClient {
    /** Bazaar prices for shards (shared by the planner, tracker, tooltips and the Chocolate Shop helper). */
    public static final BazaarPrices BAZAAR = new BazaarPrices();

    private static final int BG = 0x00000000, TITLE = 0xFF4FC3F7, WHITE = 0xFFFFFFFF, GOLD = 0xFFFFD54F, GRAY = 0xFFAAAAAA;
    private static final Pattern PLAYER_CHAT = Pattern.compile("^(?:(?:Guild|Party|Co-op|Officer) > |From |To )|^(?:\\[[^\\]]+\\] )*[A-Za-z0-9_]{2,16}: ");
    private static final Pattern QTY = Pattern.compile("(?i)(?:\\bx\\s?([\\d,]+)\\b|\\b([\\d,]+)\\s?x\\b|\\+([\\d,]+)\\b|\\b([\\d,]+) [A-Z][\\w' -]* Shards\\b)");
    private static final String[] NOT_A_CATCH = {"bazaar", "bought", "sold", "fus", "syphon", "trade", "auction",
            "buy order", "sell offer", "purchased", "withdrew", "deposited", "salvag"};

    private static ShardPlannerFeature planner;
    private static HuntingTrackerFeature tracker;
    private static ChocolateShopFeature chocolate;
    private static int ticks;

    private HuntingClient() {}

    private record Row(String left, String right, int leftColor, int rightColor) {}

    public static void register(ShardPlannerFeature p, HuntingTrackerFeature t, ChocolateShopFeature c) {
        planner = p;
        tracker = t;
        chocolate = c;
        ShardMenuReader.setDebug(p.debug::get);
        ShardSyphonWatcher.setDebug(p.debug::get);

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            ShardMenuReader.tick(mc);
            ShardSyphonWatcher.tick(mc);
            tracker.tick();
            if (tracker.isEnabled() || mc.gui.screen() instanceof AbstractContainerScreen<?>) BAZAAR.tick();
            if (++ticks % 1200 == 0) ShardOwnership.saveIfDirty();
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> ShardOwnership.save());

        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (overlay) return;
            String msg = ShardMenuReader.strip(message.getString());
            ShardSyphonWatcher.onChat(msg);
            onChat(msg);
        });

        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> onTooltip(stack, lines));

        HudManager.register(new HudWidget("Hunting Tracker", t.hudX, t.hudY, t.hudScale,
                () -> t.isEnabled() && t.showPanel.get(), HuntingClient::content)
                .where(HudWidget.Where.ANYWHERE).when(HudWidget.When.HUNTING));

        registerCommands();
    }

    // ------------------------------------------------------------------ shards from chat

    private static void onChat(String msg) {
        if (msg.isEmpty() || !msg.contains("Shard")) return;
        ShardData.Shard shard = ShardData.get().findInText(msg);
        if (shard == null) return;
        boolean debug = tracker.debug.get();
        String low = msg.toLowerCase(Locale.ROOT);
        String skip = null;
        if (PLAYER_CHAT.matcher(msg).find()) skip = "player chat";
        else for (String w : NOT_A_CATCH) if (low.contains(w)) { skip = "contains '" + w + "'"; break; }
        if (skip != null) {
            if (debug) SkyHubClient.LOGGER.info("[shard chat] skipped ({}): {}", skip, msg);
            return;
        }
        int qty = 1;
        Matcher m = QTY.matcher(msg);
        if (m.find()) {
            for (int g = 1; g <= 4; g++) if (m.group(g) != null) { qty = Math.max(1, ShardMenuReader.num(m.group(g))); break; }
        }
        if (debug) SkyHubClient.LOGGER.info("[shard chat] counted {}x {}: {}", qty, shard.name, msg);
        if (!tracker.isEnabled()) return;
        tracker.onShard(shard, qty);
        if (tracker.addToCounts.get()) ShardOwnership.addToBox(shard.id, qty);
    }

    // ------------------------------------------------------------------ tooltips

    private static void onTooltip(ItemStack stack, List<Component> lines) {
        if (stack.isEmpty() || !planner.tooltips.get()) return;
        ShardData data = ShardData.get();
        if (!data.loaded()) return;
        String name = ShardMenuReader.strip(stack.getHoverName().getString());
        Minecraft mc = Minecraft.getInstance();
        boolean shardMenu = mc.gui.screen() instanceof AbstractContainerScreen<?> cs
                && ShardMenuReader.isShardMenu(cs.getTitle().getString());
        ShardData.Shard s = shardMenu ? ShardMenuReader.identify(data, name) : data.findInText(name);
        if (s == null) return;
        // the Chocolate Shop feature adds its own lines for these (it matches them by shard name, so not in /am)
        if (!shardMenu && chocolate.isEnabled() && ChocolateShopFeature.isChocolateShard(s)) return;

        List<Component> add = new ArrayList<>();
        add.add(Component.empty());
        add.add(Component.literal("Lodestone").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD));
        if (!ShardOwnership.known(s.id) && !ShardOwnership.anyKnown()) {
            add.add(Component.literal("Open /huntingbox or /am once so I can").withStyle(ChatFormatting.GRAY));
            add.add(Component.literal("count your " + s.fullName() + "s.").withStyle(ChatFormatting.GRAY));
            lines.addAll(add);
            return;
        }

        ShardOwnership.Entry e = ShardOwnership.get(s.id);
        int have = e.have(), max = s.rarity.maxShards(), missing = Math.max(0, max - have);
        int level = s.rarity.levelFor(e.syphoned);
        add.add(Component.literal("Have: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(have + "/" + max).withStyle(ChatFormatting.WHITE))
                .append(Component.literal("  (Lvl " + level + (e.inBox > 0 ? ", " + e.inBox + " not syphoned)" : ")"))
                        .withStyle(ChatFormatting.DARK_GRAY)));
        if (missing == 0) {
            add.add(Component.literal("Maxed - don't buy any more!").withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD));
            lines.addAll(add);
            return;
        }
        add.add(Component.literal("Need ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.valueOf(missing)).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                .append(Component.literal(" more to max").withStyle(ChatFormatting.GRAY)));
        if (level < ShardRarity.MAX_LEVEL) {
            int toNext = Math.max(0, s.rarity.shardsForLevel(level + 1) - e.syphoned);
            add.add(Component.literal("Next level (" + (level + 1) + "): ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(toNext + " to syphon").withStyle(ChatFormatting.YELLOW))
                    .append(Component.literal(e.inBox >= toNext ? "  (in your box)" : "").withStyle(ChatFormatting.DARK_GRAY)));
        }
        int carried = ShardSyphonWatcher.carried(s.id);
        if (carried > 0) {
            add.add(Component.literal("+" + carried + " in your inventory (right-click to syphon)").withStyle(ChatFormatting.DARK_GRAY));
            add.add(Component.literal("Still need after those: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(String.valueOf(Math.max(0, missing - carried))).withStyle(ChatFormatting.GOLD)));
        }
        double each = planner.instantBuy() ? BAZAAR.instantBuy(s.bazaarId) : BAZAAR.buyOrder(s.bazaarId);
        int toBuy = Math.max(0, missing - carried);
        if (each > 0 && toBuy > 0) {
            add.add(Component.literal("Bazaar to max: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(coins(each * toBuy)).withStyle(ChatFormatting.GOLD)));
        }
        lines.addAll(add);
    }

    // ------------------------------------------------------------------ HUD

    private static HudWidget.Content content(boolean preview) {
        Minecraft mc = Minecraft.getInstance();
        List<Row> rows = new ArrayList<>();
        HuntingTrackerFeature.Snapshot s = tracker.snapshot();
        boolean sellOffer = "Sell Offer".equals(tracker.valueMode.get());
        rows.add(new Row("Hunting Tracker", s.started() && s.paused() ? "Paused" : "", TITLE, GRAY));
        if (preview && !s.started()) {
            rows.add(new Row("Shards", "84  (168/h)", WHITE, GOLD));
            rows.add(new Row("Value", "1.20M  (2.40M/h)", WHITE, GOLD));
            rows.add(new Row("Time", "0:30:00", WHITE, GRAY));
            rows.add(new Row("40x Grove", "320K", WHITE, GOLD));
        } else if (!s.started()) {
            rows.add(new Row("Waiting for shards...", "", GRAY, GRAY));
        } else {
            double value = 0;
            for (HuntingTrackerFeature.Line l : s.lines()) value += l.count() * BAZAAR.price(l.shard().bazaarId, sellOffer);
            rows.add(new Row("Shards", String.format(Locale.ROOT, "%,d  (%.0f/h)", s.total(), s.perHour(s.total())), WHITE, GOLD));
            rows.add(new Row("Value", coins(value) + "  (" + coins(s.perHour(value)) + "/h)", WHITE, GOLD));
            rows.add(new Row("Time", duration(s.activeMs()), WHITE, GRAY));
            int max = (int) Math.round(tracker.maxLines.get());
            for (int i = 0; i < s.lines().size() && i < max; i++) {
                HuntingTrackerFeature.Line l = s.lines().get(i);
                double p = BAZAAR.price(l.shard().bazaarId, sellOffer);
                rows.add(new Row(l.count() + "x " + l.shard().name, p > 0 ? coins(p * l.count()) : "n/a", l.shard().rarity.color, GOLD));
            }
            if (!BAZAAR.isLoaded()) rows.add(new Row(BAZAAR.status(), "", GRAY, GRAY));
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

    // ------------------------------------------------------------------ commands

    private static void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommands.literal("vishards")
                        .executes(ctx -> {
                            ctx.getSource().sendFeedback(Component.literal(
                                    "/vishards <shard> - show your count  |  /vishards set <count> <shard> - fix a count by hand")
                                    .withStyle(ChatFormatting.GRAY));
                            ChocolateShopFeature.printSummary(ctx.getSource()::sendFeedback);
                            return 1;
                        })
                        .then(ClientCommands.literal("set")
                                .then(ClientCommands.argument("count", IntegerArgumentType.integer(0))
                                        .then(ClientCommands.argument("shard", StringArgumentType.greedyString())
                                                .executes(ctx -> {
                                                    ShardData.Shard s = ShardData.get().byName(StringArgumentType.getString(ctx, "shard"));
                                                    if (s == null) {
                                                        ctx.getSource().sendError(Component.literal("No shard called that (use its name, e.g. Rabbit Cat)."));
                                                        return 0;
                                                    }
                                                    int n = IntegerArgumentType.getInteger(ctx, "count");
                                                    ShardOwnership.set(s.id, n, 0);
                                                    ShardOwnership.save();
                                                    ctx.getSource().sendFeedback(Component.literal(s.fullName() + ": " + n + "/" + s.rarity.maxShards()
                                                            + ", missing " + ShardOwnership.missing(s)).withStyle(ChatFormatting.GREEN));
                                                    return 1;
                                                }))))
                        .then(ClientCommands.argument("shard", StringArgumentType.greedyString())
                                .executes(ctx -> {
                                    ShardData.Shard s = ShardData.get().byName(StringArgumentType.getString(ctx, "shard"));
                                    if (s == null) {
                                        ctx.getSource().sendError(Component.literal("No shard called that."));
                                        return 0;
                                    }
                                    ctx.getSource().sendFeedback(Component.literal(s.fullName() + " (" + s.rarity.display() + ", "
                                            + s.ability + "): " + ShardOwnership.have(s.id) + "/" + s.rarity.maxShards()
                                            + ", missing " + ShardOwnership.missing(s)
                                            + (ShardOwnership.known(s.id) ? "" : "  (not read yet)")));
                                    return 1;
                                }))));
    }

    // ------------------------------------------------------------------ formatting

    public static String coins(double v) {
        double a = Math.abs(v);
        if (a >= 1e12) return String.format(Locale.ROOT, "%.2fT", v / 1e12);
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
