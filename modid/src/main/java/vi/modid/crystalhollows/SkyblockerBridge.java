package vi.modid.crystalhollows;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import vi.modid.client.SkyHubClient;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reads the Crystal Hollows waypoints an installed Skyblocker is already holding in memory. Nothing is sent
 * anywhere and Skyblocker is not changed. If Skyblocker is missing or renames things, this returns nothing.
 */
final class SkyblockerBridge {
    private static final String MANAGER = "de.hysky.skyblocker.skyblock.dwarven.CrystalsLocationsManager";
    private static Field waypoints;
    private static boolean broken;

    private SkyblockerBridge() {}

    /** Location name (as Skyblocker spells it) to position. */
    static Map<String, Vec3> read() {
        Map<String, Vec3> out = new LinkedHashMap<>();
        if (broken || !FabricLoader.getInstance().isModLoaded("skyblocker")) return out;
        try {
            if (waypoints == null) {
                waypoints = Class.forName(MANAGER).getDeclaredField("activeWaypoints");
                waypoints.setAccessible(true);
            }
            for (var e : ((Map<?, ?>) waypoints.get(null)).entrySet()) {
                BlockPos p = position(e.getValue());
                if (p != null) out.put(String.valueOf(e.getKey()), Vec3.atBottomCenterOf(p));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            broken = true;
            SkyHubClient.LOGGER.warn("[crystal route] cannot read Skyblocker's waypoints", ex);
        }
        return out;
    }

    private static BlockPos position(Object waypoint) throws IllegalAccessException {
        for (Class<?> c = waypoint.getClass(); c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getName().equals("pos") && BlockPos.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    return (BlockPos) f.get(waypoint);
                }
            }
        }
        return null;
    }
}
