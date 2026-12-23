package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import vi.modid.core.Features;
import vi.modid.diana.DianaChat;
import vi.modid.diana.DianaHighlightFeature;
import vi.modid.render.WorldRender;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Works out once a tick which Diana mobs should glow for {@link DianaHighlightFeature}; the two glow mixins only look
 * the entity up in that map. A mob is yours when the
 * "Spawned by: Name" line stacked with its nametag has your name. If a mob has no such line, it still counts as yours
 * when it appeared next to you right after your own "You dug out a ..." message, or is the one you cocooned.
 */
public final class DianaHighlightClient {
    private static final int OTHERS = 0x666666;
    private static final double RANGE = 64, DUG_RANGE = 8, TWIN_RANGE = 6;
    private static final long DUG_MS = 3_000;

    private record Mob(Entity body, String name, int rgb) {}

    private static DianaHighlightFeature feature;
    private static final List<Mob> mobs = new ArrayList<>();
    private static Map<Integer, Integer> glowing = Map.of(); // entity id -> RGB
    /** Every Diana nametag loaded right now, so a new one can be told apart from one that was already there. */
    private static final Set<Integer> known = new HashSet<>();
    private static final Set<Integer> dug = new HashSet<>(), logged = new HashSet<>();
    private static String dugMob;
    private static long dugAt;

    private DianaHighlightClient() {}

    public static void register(DianaHighlightFeature f) {
        feature = f;
        ChatFeed.register((message, overlay) -> {
            if (overlay) return;
            DianaChat.Event e = DianaChat.parse(message.getString());
            if (e != null && e.kind() == DianaChat.Kind.MOB) { dugMob = e.item(); dugAt = System.currentTimeMillis(); }
        });
        ClientTickEvents.END_CLIENT_TICK.register(DianaHighlightClient::tick);
        WorldRender.register(DianaHighlightClient::render);
    }

    private static void tick(Minecraft mc) {
        mobs.clear();
        if (!feature.isEnabled() || mc.player == null || mc.level == null
                || !(SkyBlockLocation.is("Hub") || Features.DIANA.diggingInHub())) {
            known.clear(); dug.clear(); logged.clear();
            glowing = Map.of();
            return;
        }
        Player me = mc.player;
        Map<Entity, String> tags = new HashMap<>(); // nametag -> which Diana mob
        List<Entity> owners = new ArrayList<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == me || e.getCustomName() == null || e.distanceToSqr(me) > RANGE * RANGE) continue;
            String n = name(e);
            if (n.toLowerCase(Locale.ROOT).contains("spawned by")) { owners.add(e); continue; }
            String mob = DianaChat.mobInTag(n);
            if (mob != null && !DianaChat.isDeadTag(n)) tags.put(e, mob);
        }

        // Each "Spawned by" line belongs to the nearest nametag, so mobs standing together don't swap owners.
        Map<Entity, String> ownerOf = new HashMap<>();
        for (Entity o : owners) {
            Entity best = null;
            for (Entity t : tags.keySet())
                if (stacked(t, o) && (best == null || t.distanceToSqr(o) < best.distanceToSqr(o))) best = t;
            if (best != null) ownerOf.put(best, name(o));
        }

        Pattern myName = Pattern.compile("(?i)(?<!\\w)" + Pattern.quote(me.getName().getString()) + "(?!\\w)");
        Map<Integer, Integer> glow = new HashMap<>();
        boolean justDug = dugMob != null && System.currentTimeMillis() - dugAt < DUG_MS;
        for (Map.Entry<Entity, String> en : tags.entrySet()) {
            Entity tag = en.getKey();
            if (known.add(tag.getId()) && justDug && en.getValue().equals(dugMob) && tag.distanceToSqr(me) < DUG_RANGE * DUG_RANGE)
                dug.add(tag.getId());
            String owner = ownerOf.get(tag);
            boolean mine = owner != null ? myName.matcher(owner).find()
                    : dug.contains(tag.getId()) || CocoonMarkerClient.isFollowing(tag.getId());
            Entity body = bodyFor(mc, tag);
            if (feature.debug.get() && logged.add(tag.getId()))
                SkyHubClient.LOGGER.info("[diana highlight] '{}' owner line='{}' mine={} body={}", name(tag), owner, mine, body);
            if (body == null || (!mine && feature.onlyMine.get())) continue;
            int rgb = mine ? DianaHighlightFeature.rgb(en.getValue()) : OTHERS;
            // Only what you can already see glows. The vanilla outline would otherwise show through walls.
            if (me.hasLineOfSight(body)) {
                glow.put(body.getId(), rgb);
                mobs.add(new Mob(body, name(tag), rgb));
            }
            // Siamese Lynxes are two cats, which can share one nametag
            Entity twin = en.getValue().equals("Siamese Lynx") ? twinOf(mc, body) : null;
            if (twin != null && me.hasLineOfSight(twin)) glow.putIfAbsent(twin.getId(), rgb);
        }
        glowing = glow;
        known.removeIf(id -> mc.level.getEntity(id) == null);
        dug.retainAll(known);
        logged.retainAll(known);
    }

    /** Used by the glow mixins: the outline colour (RGB) of this entity, or null if it shouldn't glow. */
    public static Integer glowColour(Entity e) { return glowing.isEmpty() ? null : glowing.get(e.getId()); }

    private static void render(WorldRender.Frame frame) {
        if (mobs.isEmpty() || !feature.isEnabled() || !feature.showName.get()) return;
        WorldRender.Frame f = frame.occluded(); // hidden behind blocks
        for (Mob m : mobs) {
            if (m.body().isRemoved()) continue;
            AABB box = m.body().getBoundingBox();
            f.label(m.name(), new Vec3((box.minX + box.maxX) / 2, box.maxY + 1.05, (box.minZ + box.maxZ) / 2), 1.2f, 0xFF000000 | m.rgb());
        }
    }

    /** True if two floating lines are part of the same nametag stack. */
    private static boolean stacked(Entity a, Entity b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()) < 1.5 && Math.abs(a.getY() - b.getY()) < 2.5;
    }

    /** The mob under a floating nametag, or the tag itself if it's a visible mob. Null if none is found. */
    private static Entity bodyFor(Minecraft mc, Entity tag) {
        if (isMob(tag)) return tag;
        Entity best = null;
        double bestD = Double.MAX_VALUE;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == tag || !isMob(e)) continue;
            double dy = tag.getY() - e.getY(), dh = Math.hypot(tag.getX() - e.getX(), tag.getZ() - e.getZ());
            if (dy < -0.5 || dy > 4.0 || dh > 1.5) continue;
            double d = dh + Math.abs(dy) * 0.25;
            if (d < bestD) { bestD = d; best = e; }
        }
        return best;
    }

    /** The other cat of a Siamese Lynx pair: the nearest one close by, or null. */
    private static Entity twinOf(Minecraft mc, Entity body) {
        Entity best = null;
        double bestD = TWIN_RANGE * TWIN_RANGE;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == body || e.getType() != body.getType() || !isMob(e)) continue;
            double d = e.distanceToSqr(body);
            if (d < bestD) { bestD = d; best = e; }
        }
        return best;
    }

    /** Some Diana mobs (Minos Inquisitor) are player-shaped. Real players have version 4 UUIDs, Hypixel's mobs don't. */
    private static boolean isMob(Entity e) {
        return e instanceof LivingEntity && !e.isInvisible() && !(e instanceof Player p && p.getUUID().version() == 4);
    }

    private static String name(Entity e) { return e.getCustomName() == null ? "" : Text.strip(e.getCustomName().getString()); }
}
