package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import vi.modid.core.Features;
import vi.modid.diana.DianaChat;
import vi.modid.diana.DianaHighlightFeature;
import vi.modid.render.HiddenParticles;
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
 *
 * Only one Siamese Lynx of a pair can be hit at a time. The game shows angry villager particles over that one, so only
 * that one glows. Until the particles have been seen, both glow.
 */
public final class DianaHighlightClient {
    private static final int OTHERS = 0x666666;
    private static final double RANGE = 64, DUG_RANGE = 8, TWIN_RANGE = 6, LYNX_PARTICLE_RANGE = 2;
    private static final long DUG_MS = 3_000;

    private record Mob(Entity body, String name, int rgb) {}

    private static DianaHighlightFeature feature;
    private static final Map<Integer, Mob> mobs = new HashMap<>(); // body id -> mob, only those that glow
    private static Map<Integer, Integer> glowing = Map.of(); // entity id -> RGB
    /** Every Diana nametag loaded right now, so a new one can be told apart from one that was already there. */
    private static final Set<Integer> known = new HashSet<>();
    private static final Set<Integer> dug = new HashSet<>(), logged = new HashSet<>();
    /** Every Siamese Lynx in range, and the ids of those last seen with the "hit this one" particles. */
    private static final List<Entity> lynxes = new ArrayList<>();
    private static final Set<Integer> hittable = new HashSet<>();
    /** Which two lynxes belong together, so they stay a pair when they move apart or near someone else's. */
    private static final Map<Integer, Integer> twins = new HashMap<>();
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
        HiddenParticles.register((particle, x, y, z) ->
                particle.getType() == ParticleTypes.ANGRY_VILLAGER && hidesAngryParticle(x, y, z));
    }

    private static void tick(Minecraft mc) {
        mobs.clear();
        lynxes.clear();
        if (!feature.isEnabled() || mc.player == null || mc.level == null
                || !SkyBlockLocation.inHub()) {
            known.clear(); dug.clear(); logged.clear(); hittable.clear(); twins.clear();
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
            if (body == null) continue;
            // Siamese Lynxes are two cats, which can share one nametag
            Entity twin = en.getValue().equals("Siamese Lynx") ? twinOf(mc, body) : null;
            if (en.getValue().equals("Siamese Lynx")) lynxes.add(body);
            if (twin != null) lynxes.add(twin);
            if (!mine && feature.onlyMine.get()) continue;
            int rgb = mine ? DianaHighlightFeature.rgb(en.getValue()) : OTHERS;
            boolean hitTwin = twin != null && hittable.contains(twin.getId());
            boolean hitBody = twin == null || hittable.contains(body.getId()) || !hitTwin;
            // Only what you can already see glows. The vanilla outline would otherwise show through walls.
            if (hitBody && me.hasLineOfSight(body)) {
                glow.put(body.getId(), rgb);
                mobs.put(body.getId(), new Mob(body, name(tag), rgb));
            }
            if (twin != null && (hitTwin || !hittable.contains(body.getId())) && me.hasLineOfSight(twin)) {
                glow.putIfAbsent(twin.getId(), rgb);
                if (!hitBody) mobs.putIfAbsent(twin.getId(), new Mob(twin, name(tag), rgb));
            }
        }
        if (GriffinClient.shows()) glowing = glow;
        else { glowing = Map.of(); mobs.clear(); }
        known.removeIf(id -> mc.level.getEntity(id) == null);
        dug.retainAll(known);
        logged.retainAll(known);
        hittable.removeIf(id -> mc.level.getEntity(id) == null);
        twins.keySet().removeIf(id -> mc.level.getEntity(id) == null);
    }

    /** Called for every angry villager particle the server sends: the lynx under it is the one that can be hit. */
    public static void onAngryParticle(double x, double y, double z) {
        Entity best = lynxUnder(x, y, z);
        if (best == null) return;
        double bestD = Math.hypot(x - best.getX(), z - best.getZ());
        Entity twin = twinOf(Minecraft.getInstance(), best);
        // too close together to tell whose particle it is: wait for the next one
        if (twin != null && Math.hypot(x - twin.getX(), z - twin.getZ()) - bestD < 0.25) return;
        if (twin != null) hittable.remove(twin.getId());
        if (hittable.add(best.getId()) && feature.debug.get())
            SkyHubClient.LOGGER.info("[diana highlight] lynx to hit is now {} (particle {} blocks from it)", best, bestD);
    }

    /** The nearest Siamese Lynx below a particle, or null. */
    private static Entity lynxUnder(double x, double y, double z) {
        Entity best = null;
        double bestD = LYNX_PARTICLE_RANGE;
        for (Entity e : lynxes) {
            double dy = y - e.getY();
            if (e.isRemoved() || dy < -0.5 || dy > 3.5) continue;
            double d = Math.hypot(x - e.getX(), z - e.getZ());
            if (d < bestD) { bestD = d; best = e; }
        }
        return best;
    }

    /**
     * True for an angry particle that says nothing the glow doesn't already show: it is over the lynx we know is the
     * one to hit, and that pair is glowing. Any other angry particle stays visible, so the sign is never lost.
     */
    private static boolean hidesAngryParticle(double x, double y, double z) {
        if (lynxes.isEmpty() || !feature.isEnabled() || !feature.hideLynxParticles.get()) return false;
        Entity lynx = lynxUnder(x, y, z);
        if (lynx == null || !hittable.contains(lynx.getId())) return false;
        Integer twin = twins.get(lynx.getId()); // right after a swap the glow is still on the other one
        return glowing.containsKey(lynx.getId()) || twin != null && glowing.containsKey(twin);
    }

    /** Used by the glow mixins: the outline colour (RGB) of this entity, or null if it shouldn't glow. */
    public static Integer glowColour(Entity e) { return glowing.isEmpty() ? null : glowing.get(e.getId()); }

    private static void render(WorldRender.Frame frame) {
        if (mobs.isEmpty() || !feature.isEnabled() || !feature.showName.get()) return;
        WorldRender.Frame f = frame.occluded(); // hidden behind blocks
        for (Mob m : mobs.values()) {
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

    /** The other cat of a Siamese Lynx pair, or null if it is dead or not found. First paired by being close by. */
    private static Entity twinOf(Minecraft mc, Entity body) {
        Integer paired = twins.get(body.getId());
        if (paired != null) {
            Entity twin = mc.level.getEntity(paired);
            return twin != null && twin.isAlive() ? twin : null;
        }
        Entity best = null;
        double bestD = TWIN_RANGE * TWIN_RANGE;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == body || e.getType() != body.getType() || !e.isAlive() || !isMob(e) || twins.containsKey(e.getId())) continue;
            double d = e.distanceToSqr(body);
            if (d < bestD) { bestD = d; best = e; }
        }
        if (best != null) { twins.put(body.getId(), best.getId()); twins.put(best.getId(), body.getId()); }
        return best;
    }

    /** Some Diana mobs (Minos Inquisitor) are player-shaped. Real players have version 4 UUIDs, Hypixel's mobs don't. */
    private static boolean isMob(Entity e) {
        return e instanceof LivingEntity && !e.isInvisible() && !(e instanceof Player p && p.getUUID().version() == 4);
    }

    private static String name(Entity e) { return e.getCustomName() == null ? "" : Text.strip(e.getCustomName().getString()); }
}
