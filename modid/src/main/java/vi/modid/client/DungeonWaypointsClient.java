package vi.modid.client;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import vi.modid.dungeons.DungeonRooms;
import vi.modid.dungeons.DungeonWaypointsFeature;
import vi.modid.dungeons.OdinWaypoint;
import vi.modid.dungeons.RoomShape;
import vi.modid.render.WorldRender;

import java.util.ArrayList;
import java.util.List;

/** Draws the imported waypoints of the dungeon room you are in, hidden behind blocks, and /vidwp import. */
public final class DungeonWaypointsClient {
    private DungeonWaypointsClient() {}

    private record Marker(AABB box, OdinWaypoint waypoint) {}

    private static DungeonRooms.Current room;
    private static List<OdinWaypoint> source = List.of();
    private static List<Marker> markers = List.of();

    public static void register(DungeonWaypointsFeature f) {
        DungeonRooms.register();
        SecretsTaken.register(f);
        WorldRender.register(frame -> {
            if (f.isEnabled() && DungeonRooms.current() != null) draw(f, DungeonRooms.current(), frame.occluded());
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommands.literal("vidwp")
                        .executes(ctx -> { Chat.say("Copy your Odin dungeon waypoints, then use §e/vidwp import§r."); return 1; })
                        .then(ClientCommands.literal("import").executes(ctx -> { f.importFromClipboard(); return 1; }))));
    }

    /** Draws a room's waypoints. The world positions are only worked out again when the room or the list changes. */
    public static void draw(DungeonWaypointsFeature f, DungeonRooms.Current now, WorldRender.Frame frame) {
        List<OdinWaypoint> list = f.in(now.name());
        if (!now.equals(room) || list != source) {
            room = now;
            source = list;
            markers = place(list, now.placement());
        }
        float width = f.width.get().floatValue();
        Vec3 cam = frame.cameraPos();
        for (Marker m : markers) {
            OdinWaypoint w = m.waypoint;
            if (f.hideTaken.get() && SecretsTaken.taken(now.name(), w)) continue;
            if (w.argb() >>> 24 != 0) { // see-through colours are used for waypoints that are only a name
                frame.box(m.box, w.argb(), width);
                if (w.filled()) fill(frame, m.box, (w.argb() & 0xFFFFFF) | (w.argb() >>> 24) * 2 / 5 << 24);
            }
            if (w.title() == null || !f.titles.get()) continue;
            // Move the name out of its block towards you, or the block would hide it.
            Vec3 c = m.box.getCenter(), to = cam.subtract(c);
            double far = to.length();
            Vec3 at = c.add(to.normalize().scale(Math.max(0, Math.min(0.9, far - 0.5))));
            frame.label(w.title(), at, (float) (f.titleSize.get() * Math.max(1, far / 14)), 0xFFFFFFFF);
        }
    }

    private static List<Marker> place(List<OdinWaypoint> list, RoomShape.Placement p) {
        List<Marker> out = new ArrayList<>();
        for (OdinWaypoint w : list) {
            double[] b = p.toWorld(w);
            // A little bigger than the block, so the block's own faces don't cover it.
            out.add(new Marker(new AABB(b[0], b[1], b[2], b[3], b[4], b[5]).inflate(0.003), w));
        }
        return out;
    }

    private static void fill(WorldRender.Frame frame, AABB b, int argb) {
        Vec3[] c = new Vec3[8];
        for (int i = 0; i < 8; i++) c[i] = new Vec3((i & 1) == 0 ? b.minX : b.maxX, (i & 2) == 0 ? b.minY : b.maxY, (i & 4) == 0 ? b.minZ : b.maxZ);
        int[][] faces = {{0, 1, 5, 4}, {2, 3, 7, 6}, {0, 1, 3, 2}, {4, 5, 7, 6}, {0, 2, 6, 4}, {1, 3, 7, 5}};
        for (int[] s : faces) frame.quad(c[s[0]], c[s[1]], c[s[2]], c[s[3]], argb);
    }
}
