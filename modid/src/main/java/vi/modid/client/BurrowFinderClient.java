package vi.modid.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import vi.modid.alerts.Alerts;
import vi.modid.core.ConfigManager;
import vi.modid.core.Features;
import vi.modid.diana.BurrowArrow;
import vi.modid.diana.BurrowBook;
import vi.modid.diana.BurrowBook.Target;
import vi.modid.diana.BurrowBook.Type;
import vi.modid.diana.BurrowFinderFeature;
import vi.modid.diana.DianaChat;
import vi.modid.diana.HubGround;
import vi.modid.diana.HubWarp;
import vi.modid.diana.SpadeTrail;
import vi.modid.diana.Spot;
import vi.modid.diana.TravelBook;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.render.WorldRender;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Feeds {@link BurrowBook} with the particles, clicks and chat of the game, and draws what is in it. */
public final class BurrowFinderClient {
    private static final Set<String> SPADES = Set.of("ANCESTRAL_SPADE", "ARCHAIC_SPADE", "DEIFIC_SPADE");
    // "You dug out a Griffin Burrow! (3/10)", "You finished the Griffin burrow chain! (10/10)"
    private static final Pattern DUG = Pattern.compile("^You (?:dug out a Griffin Burrow|finished the Griffin burrow chain)!(?: \\((\\d+)/(\\d+)\\))?.*");
    private static final long CLICK_MS = 5_000, ECHO_MS = 3_000, DRIP_GAP_MS = 300, ARROW_WAIT_MS = 2_500, WARP_MS = 1_000, LAND_MS = 6_000;
    private static final double DRAW_RANGE = 32, LONELY = 90, JUMP = 8, AT_BURROW = 5;
    private static final int CHUNKS_PER_TICK = 3;
    private static final int OTHER_SPOT = 0xFF8C8C8C;

    private record Aim(double[] eye, double[] look, long at) {}

    private static BurrowFinderFeature feature;
    private static final BurrowBook book = new BurrowBook();
    private static ClientLevel level;
    private static final HubGround hub = new HubGround();
    private static final BitSet hubRead = new BitSet(); // chunks of this world already in there
    private static long lastInHub; // when you were last in the Hub, 0 = the burrows from then are already forgotten

    private static final Map<Spot, Long> clicks = new HashMap<>(); // blocks you dug at in the last few seconds
    private static final Map<Spot, BurrowArrow> arrows = new HashMap<>();
    private static final Map<Spot, BurrowArrow.Reach> unsolved = new HashMap<>(); // arrows that fit no block yet
    private static long arrowWanted; // when a burrow was dug whose arrow hasn't been read yet, 0 = none

    private static Aim aim;            // your last Echo that no trail belongs to yet
    private static SpadeTrail trail;
    private static long lastDrip;
    private static boolean trailDone;
    private static Spot estimate;      // where the current trail seems to go, until it is exact

    private static TravelBook.Pick warp;
    private static HubWarp warpedTo;
    private static long warpedAt;
    private static long warpAsked;     // when a warp you're waiting for began, 0 = none
    private static boolean warpByKey;  // our key, so the time it took is known exactly
    private static Vec3 lastPos;
    private static KeyMapping warpKey;

    private BurrowFinderClient() {}

    public static void register(BurrowFinderFeature f) {
        feature = f;
        ChatFeed.register((message, overlay) -> { if (!overlay) onChat(DianaChat.clean(message.getString())); });
        AttackBlockCallback.EVENT.register((player, world, hand, pos, side) -> { clicked(player, pos); return InteractionResult.PASS; });
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            clicked(player, hit.getBlockPos());
            used(player, player.getItemInHand(hand));
            return InteractionResult.PASS;
        });
        UseItemCallback.EVENT.register((player, world, hand) -> { used(player, player.getItemInHand(hand)); return InteractionResult.PASS; });
        ClientTickEvents.END_CLIENT_TICK.register(BurrowFinderClient::tick);
        WorldRender.register(BurrowFinderClient::render);
        HudManager.register(new HudWidget("Burrow Warp", f.hintX, f.hintY, f.hintScale,
                () -> warp != null && f.warpHint.get(), BurrowFinderClient::warpHint)
                .where(HudWidget.Where.HUB).when(HudWidget.When.DIANA));
    }

    public static void registerKey(KeyMapping.Category category) {
        warpKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.modbyvi.burrow_warp",
                InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), category));
        feature.warpKey.attach(warpKey);
    }

    public static void clear() {
        book.clear();
        clicks.clear(); arrows.clear(); unsolved.clear();
        aim = null; trail = null; estimate = null; warp = null;
        arrowWanted = 0;
    }

    /** Burrows are only in the Hub. Elsewhere they are kept for a while, but nothing is drawn, read or recorded. */
    private static boolean active() {
        return feature != null && feature.isEnabled() && SkyBlockLocation.inHub();
    }

    private static boolean isSpade(ItemStack s) { return SPADES.contains(Text.skyblockId(s)); }

    // ---- what you do -----------------------------------------------------------------------------

    private static void clicked(Player player, BlockPos pos) {
        if (player != Minecraft.getInstance().player || !active() || !isSpade(player.getMainHandItem())) return;
        long now = System.currentTimeMillis();
        Spot s = new Spot(pos.getX(), pos.getY(), pos.getZ());
        clicks.put(s, now);
    }

    private static void used(Player player, ItemStack item) {
        if (player != Minecraft.getInstance().player || !active() || !feature.spade.get() || !isSpade(item)) return;
        Vec3 e = player.getEyePosition(), l = player.getLookAngle();
        aim = new Aim(new double[]{e.x, e.y, e.z}, new double[]{l.x, l.y, l.z}, System.currentTimeMillis());
    }

    private static void warpPressed(Minecraft mc) {
        long now = System.currentTimeMillis();
        if (!active() || warp == null || mc.player == null || now - warpedAt < WARP_MS) return;
        warpedAt = now;
        warpedTo = warp.warp();
        warpAsked = now;
        warpByKey = true;
        log("warp key: /warp {}, should save {} s", warpedTo.command, warp.savedSeconds());
        mc.player.connection.sendCommand("warp " + warpedTo.command);
    }

    // ---- what the game says ----------------------------------------------------------------------

    private static void onChat(String line) {
        if (feature == null || !feature.isEnabled()) return;
        long now = System.currentTimeMillis();
        if (line.startsWith("Poof! You have cleared your griffin burrows!")) { clear(); return; }
        if (DianaChat.isKilled(line)) {
            Spot lost = book.killed(now);
            if (lost != null) log("killed by your mob, burrow {} removed", lost);
            return;
        }
        if (line.startsWith("Warping...") && (warpAsked == 0 || now - warpAsked > LAND_MS)) { warpAsked = now; warpByKey = false; }
        if (warpedTo != null && now - warpedAt < 3_000 && line.toLowerCase(Locale.ROOT).contains("unlocked this fast travel")) {
            feature.disallow(warpedTo);
            ConfigManager.save();
            Chat.say("You don't have the " + warpedTo.label + " warp yet, so the Burrow Finder won't use it. Turn it back on in its Warps settings.");
            warpedTo = null;
            return;
        }
        Matcher m = DUG.matcher(line);
        if (m.matches()) {
            Player me = Minecraft.getInstance().player;
            List<Spot> clicked = recentClicks(now);
            Spot spot = me == null ? book.clickedBurrow(clicked) : book.finishedBurrow(clicked, me.getX(), me.getY(), me.getZ());
            int step = m.group(1) == null ? 0 : Integer.parseInt(m.group(1)), total = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
            boolean finished = line.startsWith("You finished") || (total > 0 && step == total);
            log("dug {} step {}/{}, last click {}, marked: {}", spot, step, total, clicked.isEmpty() ? null : clicked.get(0), spot != null && book.at(spot) != null);
            BurrowSpeedClient.TRAVEL.left(now);
            if (spot != null) {
                if (finished || total == 0) book.finished(spot, now); else book.dug(spot, step, total, now);
            }
            if (finished) {
                Player p = Minecraft.getInstance().player;
                if (feature.useSpade.get() && p != null && !book.anyWithin(p.getX(), p.getY(), p.getZ(), LONELY)) tellUseSpade();
            } else if (feature.arrow.get() && !(spot != null && arrows.containsKey(spot) && arrows.get(spot).complete() && !unsolved.containsKey(spot))) {
                arrowWanted = now;
            }
            return;
        }
        DianaChat.Event e = DianaChat.parse(line);
        Spot spot = e == null ? null : book.clickedBurrow(recentClicks(now));
        if (spot == null) return;
        if (e.kind() == DianaChat.Kind.MOB) book.halfDug(spot, Type.MOB, now);
        else if (e.kind() == DianaChat.Kind.COINS || e.dugOut()) book.halfDug(spot, Type.TREASURE, now);
    }

    /** The blocks you clicked in the last few seconds, newest first. */
    private static List<Spot> recentClicks(long now) {
        return clicks.entrySet().stream().filter(e -> now - e.getValue() < CLICK_MS)
                .sorted(Map.Entry.<Spot, Long>comparingByValue().reversed()).map(Map.Entry::getKey).toList();
    }

    private static void tellUseSpade() { if (GriffinClient.shows()) Alerts.show("Use Spade!", 0xFFFFFF55, true); }

    /** Every particle packet from the server, on the game's thread. */
    public static void onParticle(ClientboundLevelParticlesPacket p) {
        if (!active()) return;
        ParticleType<?> type = p.particle().getType();
        long now = System.currentTimeMillis();
        if (type == ParticleTypes.DUST) {
            if (feature.arrow.get() && p.count() == 0 && !clicks.isEmpty()) onDust(p, now);
        } else if (type == ParticleTypes.DRIPPING_LAVA && p.count() == 2 && p.xMaxSpeed() == -0.5f) {
            if (feature.spade.get()) onDrip(p.x(), p.y(), p.z(), now);
        } else if (type == ParticleTypes.LARGE_SMOKE) {
            // a puff on a burrow that was just dug up
            if (p.xMaxSpeed() == 0.01f && p.xDist() == 0 && p.yDist() == 0 && p.zDist() == 0) {
                Spot s = Spot.under(p.x(), p.y(), p.z());
                if (book.at(s) != null) { log("smoke on {}", s); book.remove(s, now); }
            }
        } else if (feature.near.get()) {
            boolean every = type == ParticleTypes.ENCHANT && is(p, 5, 0.05f, 0.5f, 0.4f);
            Type kind = type == ParticleTypes.ENCHANTED_HIT && is(p, 4, 0.01f, 0.5f, 0.1f) ? Type.START
                    : type == ParticleTypes.CRIT && is(p, 3, 0.01f, 0.5f, 0.1f) ? Type.MOB
                    : type == ParticleTypes.DRIPPING_LAVA && is(p, 2, 0.01f, 0.35f, 0.1f) ? Type.TREASURE : null;
            if (!every && kind == null) return;
            Spot s = Spot.under(p.x(), p.y(), p.z());
            if (kind != null && ground(s).fits()) BurrowSpeedClient.SPOTS.add(s);
            if (book.seen(s, kind, now)) log("burrow at {} ({}), particle y {}", s, kind, p.y());
        }
    }

    private static boolean is(ClientboundLevelParticlesPacket p, int count, float speed, float wide, float high) {
        return p.count() == count && Math.abs(p.xMaxSpeed() - speed) < 1e-4f && Math.abs(p.xDist() - wide) < 0.006f
                && Math.abs(p.yDist() - high) < 0.006f && Math.abs(p.zDist() - wide) < 0.006f;
    }

    private static void onDust(ClientboundLevelParticlesPacket p, long now) {
        BurrowArrow.Reach reach = BurrowArrow.Reach.of(p.xDist(), p.yDist(), p.zDist());
        if (reach == null) return;
        for (Spot s : clicks.keySet()) {
            BurrowArrow a = arrows.computeIfAbsent(s, BurrowArrow::new);
            if (a.add(p.x(), p.y(), p.z()) && !solve(a, reach, now)) unsolved.put(s, reach);
        }
    }

    private static boolean solve(BurrowArrow a, BurrowArrow.Reach reach, long now) {
        List<Spot> spots = a.targets(reach, BurrowFinderClient::ground, s -> feature.learnSpots.get() && BurrowSpeedClient.SPOTS.has(s));
        log("arrow over {} ({}) points at {}, first one found before: {}", a.origin(), reach, spots,
                !spots.isEmpty() && BurrowSpeedClient.SPOTS.has(spots.get(0)));
        if (spots.isEmpty()) return false;
        book.arrow(a.origin(), spots, now);
        arrowWanted = 0;
        return true;
    }

    private static void onDrip(double x, double y, double z, long now) {
        double far = trail == null ? Double.MAX_VALUE : Math.hypot(Math.hypot(x - trail.last()[0], y - trail.last()[1]), z - trail.last()[2]);
        if (trail == null || now - lastDrip > DRIP_GAP_MS || far > 3) {
            if (aim == null || now - aim.at() > ECHO_MS) return;
            trail = new SpadeTrail(aim.eye(), aim.look());
            aim = null;
            trailDone = false;
            estimate = null;
        } else if (far == 0) return;
        lastDrip = now;
        trail.add(x, y, z);
        if (trailDone) return;
        SpadeTrail.Guess g = trail.guess(BurrowFinderClient::ground);
        if (g == null) return;
        if (estimate != null && !estimate.equals(g.spot())) { book.forget(estimate); estimate = null; }
        boolean known = book.at(g.spot()) != null;
        if (book.spade(g.spot(), now) != null && !known) estimate = g.spot();
        if (g.exact()) { trailDone = true; arrowWanted = 0; }
        if (g.exact() || trail.size() % 10 == 0) log("spade trail, {} drips: {} exact={}", trail.size(), g.spot(), g.exact());
    }

    /** Remembers the ground of the chunks that loaded, a few per tick, so far guesses can be checked too. */
    private static void readGround(ClientLevel l) {
        int left = CHUNKS_PER_TICK;
        for (int cx = HubGround.MIN_CX; cx <= HubGround.MAX_CX; cx++) for (int cz = HubGround.MIN_CZ; cz <= HubGround.MAX_CZ; cz++) {
            int i = HubGround.chunk(cx, cz);
            if (hubRead.get(i) || !loaded(l, cx, cz)) continue;
            hub.read(cx, cz, BurrowFinderClient::ground);
            hubRead.set(i);
            if (--left == 0) return;
        }
    }

    /** ClientLevel.hasChunk always says yes, and a chunk that isn't there reads as air. */
    private static boolean loaded(ClientLevel l, int cx, int cz) { return l.getChunkSource().getChunkNow(cx, cz) != null; }

    private static Spot.Ground ground(Spot s) {
        ClientLevel l = Minecraft.getInstance().level;
        if (l == null) return Spot.Ground.UNKNOWN;
        if (!loaded(l, s.x() >> 4, s.z() >> 4)) return hub.at(s);
        BlockPos pos = new BlockPos(s.x(), s.y(), s.z());
        boolean grass = l.getBlockState(pos).is(Blocks.GRASS_BLOCK) || clicks.containsKey(s) && l.getBlockState(pos).isAir();
        if (!grass) return Spot.Ground.BAD;
        BlockState above = l.getBlockState(pos.above());
        if (above.isAir()) return Spot.Ground.GOOD;
        return above.getCollisionShape(l, pos.above()).isEmpty() || above.is(BlockTags.LEAVES) || above.is(BlockTags.FENCES)
                ? Spot.Ground.OVERGROWN : Spot.Ground.BAD;
    }

    // ---- every tick --------------------------------------------------------------------------------

    private static void tick(Minecraft mc) {
        while (warpKey != null && warpKey.consumeClick()) warpPressed(mc);
        forgetOld(System.currentTimeMillis());
        if (mc.level != level) { // burrows stay yours in every Hub, so they are kept for a while
            level = mc.level;
            clicks.clear(); arrows.clear(); unsolved.clear();
            aim = null; trail = null;
            arrowWanted = 0;
            hubRead.clear();
        }
        warp = null;
        if (mc.player == null || mc.level == null || !active()) {
            lastPos = null;
            warpAsked = 0;
            BurrowSpeedClient.TRAVEL.stop();
            return;
        }

        long now = System.currentTimeMillis();
        clicks.values().removeIf(at -> now - at > CLICK_MS);
        arrows.keySet().retainAll(clicks.keySet());
        unsolved.keySet().retainAll(clicks.keySet());
        if (mc.level.getGameTime() % 10 == 0)
            unsolved.entrySet().removeIf(e -> solve(arrows.get(e.getKey()), e.getValue(), now));
        if (arrowWanted != 0 && now - arrowWanted > ARROW_WAIT_MS) {
            arrowWanted = 0;
            log("no arrow read for the last burrow, {} arrows fit no block", unsolved.size());
            if (feature.useSpade.get() && isSpade(mc.player.getMainHandItem())) tellUseSpade();
        }

        readGround(mc.level);
        Vec3 me = mc.player.position();
        travel(me, now);
        List<Target> dropped = book.tick(me.x, me.y, me.z, isSpade(mc.player.getMainHandItem()), BurrowFinderClient::ground, now);
        for (Target t : dropped)
            log("dropped {} from {}, type {}, {} blocks away, block fits: {}", t.spot, t.source, t.type,
                    Math.round(t.spot.distance(me.x, me.y, me.z)), ground(t.spot));
        if (!dropped.isEmpty() && book.targets().isEmpty() && feature.useSpade.get() && isSpade(mc.player.getMainHandItem())) tellUseSpade();
        Target next = book.next();
        if (next != null && GriffinClient.shows()) warp = BurrowSpeedClient.TRAVEL.pick(next.spot, me.x, me.y, me.z, feature.allowedWarps(), feature.warpSaves.get());
    }

    /** Clears the burrows once you've been out of the Hub for the time you set. Being logged off counts too. */
    private static void forgetOld(long now) {
        boolean inHub = SkyBlockLocation.inHub();
        long limit = Math.round(feature.forgetMinutes.get() * 60_000);
        // the island is unknown for a moment while switching Hubs, which is not leaving
        boolean left = !inHub && (!SkyBlockLocation.islandNow().isEmpty() || now - lastInHub >= 10_000);
        if (lastInHub != 0 && (limit == 0 ? left : now - lastInHub >= limit)) {
            log("out of the Hub for {} s, {} burrows forgotten", (now - lastInHub) / 1000, book.targets().size());
            clear();
            lastInHub = 0;
        }
        if (inHub) lastInHub = now;
    }

    /** Times your warps and your trips to burrows. */
    private static void travel(Vec3 me, long now) {
        TravelBook travel = BurrowSpeedClient.TRAVEL;
        if (warpAsked != 0) {
            HubWarp at = lastPos != null && lastPos.distanceTo(me) > JUMP ? HubWarp.at(me.x, me.y, me.z) : null;
            if (at != null) {
                log("landed at {} after {} ms", at, now - warpAsked);
                travel.landed(at, warpByKey ? now - warpAsked : 0, now);
                warpAsked = 0;
            } else if (now - warpAsked > LAND_MS) warpAsked = 0;
        }
        lastPos = me;
        travel.at(me.x, me.y, me.z, now);
        for (Target t : book.targets()) travel.near(t.spot, t.born(), me.x, me.y, me.z, now);
    }

    /** True while you stand at a burrow that is still to dig. */
    static boolean atBurrow() {
        Player p = Minecraft.getInstance().player;
        return p != null && book.anyWithin(p.getX(), p.getY(), p.getZ(), AT_BURROW);
    }

    /** True while the finder is on but doesn't know any burrow. */
    static boolean lost() { return feature != null && feature.isEnabled() && book.targets().isEmpty(); }

    // ---- drawing ------------------------------------------------------------------------------------

    private static HudWidget.Content warpHint(boolean preview) {
        TravelBook.Pick w = preview ? new TravelBook.Pick(HubWarp.CASTLE, 3.2) : warp;
        if (w == null) return null;
        String text = "Warp: " + w.warp().label + (warpKey == null || warpKey.isUnbound() ? "" : " [" + warpKey.getTranslatedKeyMessage().getString() + "]")
                + String.format(Locale.ROOT, " saves %.1fs", w.savedSeconds());
        Font font = Minecraft.getInstance().font;
        int width = font.width(text) + 6;
        return new HudWidget.Content() {
            public int width() { return width; }
            public int height() { return 12; }
            public void draw(GuiGraphicsExtractor g) { g.text(font, text, 3, 2, 0xFF4FC3F7); }
        };
    }

    private static void render(WorldRender.Frame f) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level != level || !active() || !GriffinClient.shows() || book.targets().isEmpty()) return;
        Vec3 cam = f.cameraPos();
        float width = feature.lineWidth.get().floatValue();
        Target next = book.next();
        List<Target> farFirst = new ArrayList<>(book.targets()); // so a near burrow covers the ones behind it
        farFirst.sort(Comparator.comparingDouble((Target t) -> t.spot.distance(cam.x, cam.y, cam.z)).reversed());
        if (feature.others.get()) for (Target t : farFirst) for (Spot s : t.others) box(f, cam, s, OTHER_SPOT);
        for (Target t : farFirst) draw(f, cam, mc.player.position(), t, t == next, width);
        if (next == null) return;
        if (feature.line.get())
            f.line(cam.add(mc.player.getLookAngle()), closeBy(cam, top(next.spot)), feature.colorOf(next, true), width);
        if (feature.orderLines.get()) {
            List<Target> order = book.order();
            for (int i = 0; i + 1 < order.size(); i++)
                f.line(closeBy(cam, top(order.get(i).spot)), closeBy(cam, top(order.get(i + 1).spot)), 0xFFFFFFFF, Math.max(1, width / 2));
        }
    }

    private static void draw(WorldRender.Frame f, Vec3 cam, Vec3 me, Target t, boolean isNext, float width) {
        int color = feature.colorOf(t, isNext);
        double dist = t.spot.distance(me.x, me.y, me.z);
        double k = box(f, cam, t.spot, color);
        Vec3 d = closeBy(cam, top(t.spot));
        if (feature.beam.get() && dist >= feature.beamFrom.get()) f.line(d, new Vec3(d.x, d.y + 80, d.z), color, width);
        if (!feature.text.get()) return;
        float size = (float) (Math.max(1.0, top(t.spot).distanceTo(cam) * k / 6.0) * feature.textSize.get());
        f.label(name(t) + (dist < 4 ? "" : String.format(Locale.ROOT, " (%.0fm)", dist)), new Vec3(d.x, d.y + 0.9 * size, d.z), size, color);
    }

    private static String name(Target t) {
        String kind = t.type == null ? t.seen() ? "Burrow" : "Guess" : switch (t.type) {
            case START -> "Start"; case MOB -> "Mob"; case TREASURE -> "Treasure";
        };
        if (feature.step.get() && t.step > 0) kind += " " + t.step + "/" + t.total;
        return t.dug > 0 ? kind + ", dig again" : kind;
    }

    /** Fills the block with one color, and returns how much closer to you than the real one it was drawn. */
    private static double box(WorldRender.Frame f, Vec3 cam, Spot s, int color) {
        Vec3 real = top(s), d = closeBy(cam, real);
        double k = real.distanceTo(cam) > DRAW_RANGE ? DRAW_RANGE / real.distanceTo(cam) : 1, h = 0.502 * k;
        f.solidBox(new AABB(d.x - h, d.y - 1.002 * k, d.z - h, d.x + h, d.y + 0.002 * k, d.z + h), color);
        return k;
    }

    private static Vec3 top(Spot s) { return new Vec3(s.x() + 0.5, s.y() + 1, s.z() + 0.5); }

    /** Fog swallows anything far off, so those are drawn on the same line of sight but close by. */
    private static Vec3 closeBy(Vec3 cam, Vec3 p) {
        double d = p.distanceTo(cam);
        return d <= DRAW_RANGE ? p : cam.add(p.subtract(cam).scale(DRAW_RANGE / d));
    }

    private static void log(String text, Object... args) {
        if (feature.debug.get()) SkyHubClient.LOGGER.info("[burrow finder] " + text, args);
    }
}
