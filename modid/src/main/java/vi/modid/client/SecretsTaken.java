package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.WallSkullBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;
import vi.modid.dungeons.DungeonRooms;
import vi.modid.dungeons.DungeonRun;
import vi.modid.dungeons.DungeonWaypointsFeature;
import vi.modid.dungeons.OdinWaypoint;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Remembers which secret waypoints were taken this run, so they stop being drawn. A secret counts as taken when you
 * click its chest, lever or skull, when its chest is seen open, when the item lying there is picked up near you, or
 * when a bat dies there. Only watches; it never clicks or picks up anything.
 */
public final class SecretsTaken {
    private SecretsTaken() {}

    /** How far from its waypoint an item may lie, and a bat may die, in blocks. Bats fly about, so theirs is wider. */
    private static final double ITEM_REACH = 1.8, BAT_REACH = 2.3, NAMED_BAT_REACH = 10;
    private static final double ITEM_PLAYER_REACH = 6;
    private static final float SECRET_BAT_VOLUME = 0.1f;

    private record Key(String room, OdinWaypoint waypoint) {}

    private static final Set<Key> TAKEN = new HashSet<>();
    private static DungeonWaypointsFeature feature;
    private static Object lastLevel;
    private static int ticks;
    private static Key lastClicked;
    private static long lastClickedAt, lastBatAt;

    public static boolean taken(String room, OdinWaypoint w) { return w.secret() && TAKEN.contains(new Key(room, w)); }

    public static void register(DungeonWaypointsFeature f) {
        feature = f;
        ClientTickEvents.END_CLIENT_TICK.register(SecretsTaken::tick);
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide()) clicked(hit.getBlockPos());
            return InteractionResult.PASS;
        });
        ClientEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            Minecraft mc = Minecraft.getInstance();
            if (entity instanceof ItemEntity && level == mc.level && mc.player != null && entity.distanceTo(mc.player) <= ITEM_PLAYER_REACH)
                take("item", nearest(entity.getX(), entity.getY() + 0.25, entity.getZ(), ITEM_REACH, w -> !clickable(w)));
        });
        DungeonRun.onChat(s -> {
            // you click a locked chest before its lever is pulled: that secret is still there
            if (s.equals("That chest is locked!") && lastClicked != null && System.currentTimeMillis() - lastClickedAt < 2000) {
                TAKEN.remove(lastClicked);
                lastClicked = null;
                log("locked chest, waypoint is back");
            }
        });
    }

    private static void tick(Minecraft mc) {
        if (mc.level != lastLevel) { lastLevel = mc.level; TAKEN.clear(); lastClicked = null; }
        DungeonRooms.Current room = DungeonRooms.current();
        if (++ticks % 5 != 0 || room == null || mc.level == null) return;
        // a chest somebody else opened
        for (OdinWaypoint w : feature.in(room.name())) {
            if (w.secret() && !taken(room.name(), w) && mc.level.getBlockEntity(block(w)) instanceof ChestBlockEntity c && c.getOpenNess(1f) > 0)
                take("open chest", new Key(room.name(), w));
        }
    }

    private static void clicked(BlockPos pos) {
        DungeonRooms.Current room = DungeonRooms.current();
        if (room == null) return;
        for (OdinWaypoint w : feature.in(room.name())) {
            if (!w.secret() || taken(room.name(), w) || !block(w).equals(pos) || !clickable(w)) continue;
            lastClicked = new Key(room.name(), w);
            lastClickedAt = System.currentTimeMillis();
            take("click", lastClicked);
            return;
        }
    }

    /** Every sound the server sends. The bats that are secrets squeak much quieter than others. */
    public static void sound(ClientboundSoundPacket p) {
        if (DungeonRooms.current() == null || p.getVolume() != SECRET_BAT_VOLUME) return;
        var id = p.getSound().value().location();
        if (!id.equals(SoundEvents.BAT_DEATH.location()) && !id.equals(SoundEvents.BAT_HURT.location())) return;
        long now = System.currentTimeMillis();
        if (now - lastBatAt < 500) return; // hurt and death of the same bat
        Key bat = nearest(p.getX(), p.getY(), p.getZ(), NAMED_BAT_REACH, w -> !clickable(w) && w.title() != null && w.title().toLowerCase(Locale.ROOT).contains("bat"));
        if (bat == null) bat = nearest(p.getX(), p.getY(), p.getZ(), BAT_REACH, w -> !clickable(w));
        if (bat != null) lastBatAt = now;
        take("bat", bat);
    }

    private static void take(String how, Key k) {
        if (k == null) return;
        TAKEN.add(k);
        log(how + " took '" + k.waypoint.title() + "' in " + k.room);
    }

    private static void log(String s) { if (DungeonRun.debug()) SkyHubClient.LOGGER.info("[dungeon] secret: {}", s); }

    /** The closest secret of this room that is still there, or null if none is within reach. */
    private static Key nearest(double x, double y, double z, double reach, Predicate<OdinWaypoint> which) {
        DungeonRooms.Current room = DungeonRooms.current();
        if (room == null) return null;
        Key best = null;
        double bestSq = reach * reach;
        for (OdinWaypoint w : feature.in(room.name())) {
            if (!w.secret() || taken(room.name(), w) || !which.test(w)) continue;
            double d = Vec3.atCenterOf(block(w)).distanceToSqr(x, y, z);
            if (d <= bestSq) { bestSq = d; best = new Key(room.name(), w); }
        }
        return best;
    }

    private static BlockPos block(OdinWaypoint w) {
        var p = DungeonRooms.current().placement();
        return new BlockPos(p.blockX(w), w.y(), p.blockZ(w));
    }

    /** True if the secret is a block you click, not an item or a bat. */
    private static boolean clickable(OdinWaypoint w) {
        var b = Minecraft.getInstance().level.getBlockState(block(w)).getBlock();
        return b instanceof ChestBlock || b instanceof LeverBlock || b instanceof SkullBlock || b instanceof WallSkullBlock;
    }
}
