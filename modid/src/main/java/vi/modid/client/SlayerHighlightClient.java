package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import vi.modid.core.Features;
import vi.modid.render.WorldRender;
import vi.modid.slayer.SlayerHighlightFeature;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Finds slayer bosses once a tick and outlines them for {@link SlayerHighlightFeature}.
 * Hypixel shows a boss as a floating nametag ("☠ Revenant Horror 1.5M❤") with a "Spawned by: Name"
 * line just under it; the mob itself is the living entity right below the tag.
 */
public final class SlayerHighlightClient {
    private static final int MINE = 0xFFFF5555, OTHERS = 0xFFAAAAAA;
    /** Lower-case pieces of every slayer boss name (all tiers). */
    private static final String[] BOSS_KEYS = {
            "revenant horror", "atoned horror",            // Zombie
            "tarantula broodfather", "conjoined brood",    // Spider
            "sven packmaster", "packmaster soul",          // Wolf
            "voidgloom seraph",                            // Enderman
            "inferno demonlord",                           // Blaze
            "bloodfiend"                                   // Vampire (Riftstalker Bloodfiend)
    };

    private static final java.util.regex.Pattern COLOUR = java.util.regex.Pattern.compile("§.");

    private record Boss(Entity tag, Entity body, String name, boolean mine) {}

    private static SlayerHighlightFeature feature;
    private static final List<Boss> bosses = new ArrayList<>();
    private static final Set<Integer> logged = new HashSet<>();
    private static int ticks;

    private SlayerHighlightClient() {}

    public static void register(SlayerHighlightFeature f) {
        feature = f;
        ClientTickEvents.END_CLIENT_TICK.register(SlayerHighlightClient::tick);
        WorldRender.register(SlayerHighlightClient::render);
    }

    private static void tick(Minecraft mc) {
        bosses.clear();
        if (!feature.isEnabled() || mc.player == null || mc.level == null) { logged.clear(); return; }
        ticks++;
        Player me = mc.player;
        String myName = me.getName().getString().toLowerCase(Locale.ROOT);

        List<Entity> tags = new ArrayList<>();
        List<Entity> myOwners = new ArrayList<>(), anyOwners = new ArrayList<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == me || e.distanceToSqr(me) > 64 * 64) continue;
            String n = name(e);
            if (n == null) continue;
            String low = n.toLowerCase(Locale.ROOT);
            if (low.contains("spawned by")) {
                anyOwners.add(e);
                if (low.contains(myName)) myOwners.add(e);
            } else if (isBoss(low)) tags.add(e);
        }

        boolean svenHelper = Features.SVEN_T5 != null && Features.SVEN_T5.isEnabled();
        for (Entity tag : tags) {
            String n = name(tag);
            String low = n.toLowerCase(Locale.ROOT);
            if (svenHelper && low.contains("packmaster soul")) continue; // the Sven T5 Helper draws that one
            // Yours only if your own "Spawned by" line is right by it. No line at all = can't tell, so it
            // only counts when "Only Highlight My Bosses" is off.
            boolean mine = near(tag, myOwners, 3.5);
            if (feature.debug.get() && logged.add(tag.getId()))
                SkyHubClient.LOGGER.info("[slayer highlight] boss '{}' mine={} spawned-by lines nearby={}", n, mine,
                        anyOwners.stream().filter(o -> o.distanceToSqr(tag) < 4 * 4).map(SlayerHighlightClient::name).toList());
            if (feature.onlyMine.get() && !mine) continue;
            bosses.add(new Boss(tag, bodyFor(mc, tag, low.contains("bloodfiend")), n, mine));
        }
        if (ticks % 200 == 0) logged.removeIf(id -> mc.level.getEntity(id) == null);
    }

    private static void render(WorldRender.Frame fr) {
        if (!feature.isEnabled() || bosses.isEmpty()) return;
        WorldRender.Frame f = fr.occluded(); // never through walls
        for (Boss b : bosses) {
            if (b.tag().isRemoved()) continue;
            int col = b.mine() ? MINE : OTHERS;
            AABB box;
            if (b.body() != null && !b.body().isRemoved()) box = b.body().getBoundingBox().inflate(0.15);
            else {
                Vec3 t = b.tag().position();
                box = new AABB(t.x - 0.5, t.y - 2.0, t.z - 0.5, t.x + 0.5, t.y - 0.1, t.z + 0.5);
            }
            f.box(box, col, 3f);
            if (feature.showName.get())
                f.label(b.name(), new Vec3((box.minX + box.maxX) / 2, box.maxY + 0.6, (box.minZ + box.maxZ) / 2), 1.2f, col);
        }
    }

    private static boolean isBoss(String low) {
        for (String k : BOSS_KEYS) if (low.contains(k)) return true;
        return false;
    }

    private static boolean near(Entity e, List<Entity> others, double r) {
        for (Entity o : others) if (o.distanceToSqr(e) < r * r) return true;
        return false;
    }

    /** The mob a floating nametag belongs to: the tag itself if it's a visible mob, else the nearest mob just below it. */
    private static Entity bodyFor(Minecraft mc, Entity tag, boolean playerModel) {
        if (canBeBody(tag, playerModel)) return tag;
        Vec3 t = tag.position();
        Entity best = null; double bestD = Double.MAX_VALUE;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == tag || !canBeBody(e, playerModel)) continue;
            Vec3 p = e.position();
            double dy = t.y - p.y;
            if (dy < -0.5 || dy > 4.0) continue;
            double dh = Math.hypot(p.x - t.x, p.z - t.z);
            if (dh > 1.5) continue;
            double d = dh + Math.abs(dy) * 0.25;
            if (d < bestD) { bestD = d; best = e; }
        }
        return best;
    }

    /**
     * The vampire boss is a player model ({@code playerModel}), every other boss is a mob. Real players have
     * version 4 UUIDs, Hypixel's player-shaped mobs do not.
     */
    private static boolean canBeBody(Entity e, boolean playerModel) {
        if (!(e instanceof LivingEntity) || e.isInvisible()) return false;
        return playerModel ? e instanceof Player p && p.getUUID().version() != 4 : !(e instanceof Player);
    }

    private static String name(Entity e) {
        try {
            if (e.getCustomName() == null) return null;
            String s = e.getCustomName().getString();
            // most names have no colour codes: don't build the pattern for every mob every tick
            return (s.indexOf('§') < 0 ? s : COLOUR.matcher(s).replaceAll("")).trim();
        } catch (RuntimeException ex) { return null; }
    }
}
