package vi.modid.client;

import com.mojang.authlib.properties.Property;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import vi.modid.core.Features;
import vi.modid.diana.CocoonMarkerFeature;
import vi.modid.diana.DianaChat;
import vi.modid.render.WorldRender;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.Text;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Marks Diana mobs you cocooned. The chat line says which mob; the spot comes from the mob's nametag just before it died
 * and from the egg sacs (armour stands wearing a sac head) that appear there. About 6.4 s later the mob hatches at that
 * spot with full health. From then on the marker follows its nametag, but only while you can actually see the mob, so it
 * always means "last seen here" and never gives away a position through walls.
 */
public final class CocoonMarkerClient {
    private static final long HATCH_MS = 6_400;
    /** Hatches vary a little (6.3-7.7 s seen), so start looking for the new nametag slightly early. */
    private static final long LOOK_FROM_MS = 5_000;
    private static final long EGG_SEARCH_MS = 2_000, TAG_MEMORY_MS = 3_000, GONE_MS = 3_000;
    private static final double EGG_RANGE = 40, EGG_FROM_TAG = 12, FRESH_RANGE = 8, WANDER_RANGE = 32;
    private static final double ARRIVED = 10, DIED_NEAR = 24, DRAW_RANGE = 32;
    private static final int COCOON_COLOR = 0xFFFF55FF, HATCHED_COLOR = 0xFFFF5555;
    /** Skin of the egg sac heads. */
    private static final String SAC_SKIN = "4ceb0ed8fc2272b3d3d820676d52a38e7b2e8da8c687a233e0dabaa16c0e96df";
    /** Mob nametags have a level or a health bar; anything else with a mob's name in it is not a mob. */
    private static final Pattern MOB_TAG = Pattern.compile("\\[Lv\\s?\\d+]|❤");
    private static final Pattern DEAD_TAG = Pattern.compile("(?:^|\\s)0(?:/[\\d.,]+[kKmMbB]?)?❤");

    private static final class Marker {
        final String mob;
        final long since;
        Vec3 pos;
        boolean fromTag;    // the spot came from the mob's own nametag
        boolean eggFound;
        int tagId = -1;     // the hatched mob's nametag, while loaded
        long missingSince;  // standing at the marker without finding the mob
        Marker(String mob, long since, Vec3 pos, boolean fromTag) { this.mob = mob; this.since = since; this.pos = pos; this.fromTag = fromTag; }
    }

    private record Tag(int id, String mob, Vec3 pos, boolean dead, long seen) {}

    private static CocoonMarkerFeature feature;
    private static final List<Marker> markers = new ArrayList<>();
    private static final Map<Integer, Tag> tags = new HashMap<>();
    private static ClientLevel level;

    private CocoonMarkerClient() {}

    public static void register(CocoonMarkerFeature f) {
        feature = f;
        ChatFeed.register((message, overlay) -> {
            if (overlay || !feature.isEnabled()) return;
            String mob = DianaChat.cocoonedMob(message.getString());
            if (mob != null && feature.wants(mob)) onCocoon(Minecraft.getInstance(), mob);
        });
        ClientTickEvents.END_CLIENT_TICK.register(CocoonMarkerClient::tick);
        WorldRender.register(CocoonMarkerClient::render);
    }

    public static void clear() { markers.clear(); }

    private static void onCocoon(Minecraft mc, String mob) {
        if (mc.player == null || mc.level == null) return;
        long now = System.currentTimeMillis();
        Vec3 me = mc.player.position();
        Tag best = null;
        for (Tag t : tags.values()) {
            if (!t.mob().equals(mob) || now - t.seen() > TAG_MEMORY_MS) continue;
            if (best == null || (t.dead() && !best.dead())
                    || (t.dead() == best.dead() && t.pos().distanceToSqr(me) < best.pos().distanceToSqr(me))) best = t;
        }
        Vec3 pos = best != null ? best.pos() : me;
        // cocooning a hatched mob again replaces its old marker
        markers.removeIf(m -> m.mob.equals(mob) && now - m.since > LOOK_FROM_MS && m.pos.distanceToSqr(pos) < EGG_FROM_TAG * EGG_FROM_TAG);
        markers.add(new Marker(mob, now, pos, best != null));
        log("cocooned {} at {} (from {})", mob, pos, best != null ? "nametag" : "your position");
    }

    private static void tick(Minecraft mc) {
        if (mc.level != level) { level = mc.level; markers.clear(); tags.clear(); } // other lobby or island: the mob is gone
        if (!feature.isEnabled() || mc.player == null || mc.level == null) { markers.clear(); tags.clear(); return; }
        if (markers.isEmpty() && !Features.DIANA.diggingInHub()) { tags.clear(); return; }

        long now = System.currentTimeMillis();
        readTags(mc, now);
        Vec3 me = mc.player.position();
        long keep = (long) (feature.keepMinutes.get() * 60_000);
        for (Iterator<Marker> it = markers.iterator(); it.hasNext(); ) {
            Marker m = it.next();
            long age = now - m.since;
            if (!m.eggFound && age < EGG_SEARCH_MS) findEgg(mc, m);
            String done = age > keep ? "time ran out" : age > LOOK_FROM_MS ? follow(mc, m, me, now) : null;
            if (done != null) {
                log("removed {} marker at {}: {}", m.mob, m.pos, done);
                it.remove();
            }
        }
    }

    /** Remembers every Diana mob nametag in view, including ones that vanished in the last few seconds. */
    private static void readTags(Minecraft mc, long now) {
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e.getCustomName() == null) continue;
            String name = Text.strip(e.getCustomName().getString());
            String mob = DianaChat.mobIn(name);
            if (mob == null || !MOB_TAG.matcher(name).find()) continue;
            // the tag floats above the mob's head; mark the ground instead
            tags.put(e.getId(), new Tag(e.getId(), mob, e.position().add(0, -2, 0), DEAD_TAG.matcher(name).find(), now));
        }
        tags.values().removeIf(t -> now - t.seen() > TAG_MEMORY_MS);
    }

    /** Moves a new marker onto the egg sacs, in case the nametag guess was a different mob or there was none. */
    private static void findEgg(Minecraft mc, Marker m) {
        double range = m.fromTag ? EGG_FROM_TAG : EGG_RANGE;
        Entity best = null;
        double bestD = range * range;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof ArmorStand stand) || !isSac(stand)) continue;
            double dx = e.getX() - m.pos.x, dz = e.getZ() - m.pos.z, d = dx * dx + dz * dz;
            if (d < bestD && !takenByOther(m, e)) { bestD = d; best = e; }
        }
        if (best == null) return;
        m.eggFound = true;
        m.pos = new Vec3(best.getX(), m.fromTag ? m.pos.y : best.getY(), best.getZ());
        log("egg sacs of {} found at {}", m.mob, best.position());
    }

    private static boolean takenByOther(Marker m, Entity egg) {
        for (Marker o : markers)
            if (o != m && o.eggFound && o.tagId < 0 && Math.hypot(o.pos.x - egg.getX(), o.pos.z - egg.getZ()) < 1.5) return true;
        return false;
    }

    private static boolean isSac(ArmorStand stand) {
        ResolvableProfile profile = stand.getItemBySlot(EquipmentSlot.HEAD).get(DataComponents.PROFILE);
        if (profile == null) return false;
        for (Property p : profile.partialProfile().properties().get("textures")) {
            try {
                if (new String(Base64.getDecoder().decode(p.value()), StandardCharsets.UTF_8).contains(SAC_SKIN)) return true;
            } catch (IllegalArgumentException ignored) { /* not base64: not a sac */ }
        }
        return false;
    }

    /** Keeps the marker on the hatched mob. Returns why the marker is finished, or null to keep it. */
    private static String follow(Minecraft mc, Marker m, Vec3 me, long now) {
        if (m.tagId >= 0) {
            Tag t = tags.get(m.tagId);
            Entity e = mc.level.getEntity(m.tagId);
            if (t != null && t.dead()) return "killed";
            if (e != null) {
                if (t != null && mc.player.hasLineOfSight(e)) m.pos = t.pos();
                m.missingSince = 0;
                return null;
            }
            // Gone while you were next to it: it died. Gone while you were far off: it's just out of range.
            if (t != null && t.pos().distanceToSqr(me) < DIED_NEAR * DIED_NEAR) return "mob gone nearby";
            m.tagId = -1;
        }

        double range = now - m.since < HATCH_MS * 2 ? FRESH_RANGE : WANDER_RANGE;
        Tag best = null;
        for (Tag t : tags.values()) {
            if (!t.mob().equals(m.mob) || t.dead() || t.seen() != now || followed(t.id())) continue;
            if (t.pos().distanceToSqr(m.pos) < range * range
                    && (best == null || t.pos().distanceToSqr(m.pos) < best.pos().distanceToSqr(m.pos))) best = t;
        }
        if (best != null) {
            m.tagId = best.id();
            m.missingSince = 0;
            log("following {} from {}", m.mob, best.pos());
            return null;
        }

        boolean arrived = now - m.since > HATCH_MS + GONE_MS && m.pos.distanceToSqr(me) < ARRIVED * ARRIVED;
        if (!arrived) m.missingSince = 0;
        else if (m.missingSince == 0) m.missingSince = now;
        else if (now - m.missingSince > GONE_MS) return "nothing there";
        return null;
    }

    private static boolean followed(int id) {
        for (Marker m : markers) if (m.tagId == id) return true;
        return false;
    }

    private static void render(WorldRender.Frame f) {
        Minecraft mc = Minecraft.getInstance();
        if (markers.isEmpty() || !feature.isEnabled() || mc.player == null || mc.level != level) return;
        long now = System.currentTimeMillis();
        for (Marker m : markers) {
            Vec3 p = m.pos;
            double dist = Math.sqrt(p.distanceToSqr(mc.player.position()));
            long left = m.since + HATCH_MS - now;
            int color = left > 0 ? COCOON_COLOR : HATCHED_COLOR;
            // Fog swallows anything far off, so a distant marker is drawn on the same line of sight but close by.
            Vec3 cam = f.cameraPos();
            double camDist = p.distanceTo(cam), k = camDist > DRAW_RANGE ? DRAW_RANGE / camDist : 1;
            Vec3 d = cam.add(p.subtract(cam).scale(k));
            f.box(new AABB(d.x - 0.5 * k, d.y, d.z - 0.5 * k, d.x + 0.5 * k, d.y + 2 * k, d.z + 0.5 * k), color, 3f);
            if (feature.showBeam.get() && dist > 6)
                f.line(new Vec3(d.x, d.y + 2 * k, d.z), new Vec3(d.x, d.y + 80, d.z), color, 3f);
            String label = left > 0 ? String.format(Locale.ROOT, "%s hatches in %.1fs (%.0fm)", m.mob, left / 1000.0, dist)
                    : String.format(Locale.ROOT, "%s (%.0fm)", m.mob, dist);
            // the label keeps about the same size on screen at any distance
            float scale = (float) Math.max(1.0, camDist * k / 6.0);
            f.label(label, new Vec3(d.x, d.y + 2 * k + 0.4 * scale, d.z), scale, color);
        }
    }

    private static void log(String text, Object... args) {
        if (feature.debug.get()) SkyHubClient.LOGGER.info("[cocoon marker] " + text, args);
    }
}
