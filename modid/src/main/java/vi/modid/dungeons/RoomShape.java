package vi.modid.dungeons;

import java.util.List;

/**
 * Where a dungeon room's own corner is and how the room is turned, worked out from the 32 block map cells it covers.
 * Odin's waypoints are measured from that corner. Plain Java, no Minecraft classes, so it can be tested on its own.
 */
public final class RoomShape {
    private RoomShape() {}

    /** How a room is turned. dx, dz: the corner's offset from the centre of its cell. Names match Odin's. */
    public enum Turn {
        SOUTH(-15, -15), WEST(15, -15), NORTH(15, 15), EAST(-15, 15);
        public final int dx, dz;
        Turn(int dx, int dz) { this.dx = dx; this.dz = dz; }

        double x(double x, double z) { return switch (this) { case SOUTH -> x; case WEST -> -z; case NORTH -> -x; case EAST -> z; }; }
        double z(double x, double z) { return switch (this) { case SOUTH -> z; case WEST -> x; case NORTH -> -z; case EAST -> -x; }; }
    }

    /** A room's corner block in the world and its turn. */
    public record Placement(Turn turn, int cornerX, int cornerZ) {
        public int blockX(OdinWaypoint w) { return cornerX + (int) turn.x(w.x(), w.z()); }
        public int blockZ(OdinWaypoint w) { return cornerZ + (int) turn.z(w.x(), w.z()); }

        /** World bounds {minX, minY, minZ, maxX, maxY, maxZ} of a waypoint. Heights are not relative to the room. */
        public double[] toWorld(OdinWaypoint w) {
            double cx = blockX(w) + 0.5, cz = blockZ(w) + 0.5;
            double ax = turn.x(w.minX() - 0.5, w.minZ() - 0.5), az = turn.z(w.minX() - 0.5, w.minZ() - 0.5);
            double bx = turn.x(w.maxX() - 0.5, w.maxZ() - 0.5), bz = turn.z(w.maxX() - 0.5, w.maxZ() - 0.5);
            return new double[]{cx + Math.min(ax, bx), w.y() + w.minY(), cz + Math.min(az, bz),
                    cx + Math.max(ax, bx), w.y() + w.maxY(), cz + Math.max(az, bz)};
        }
    }

    /** World x or z of the centre of a map cell (0 to 5). */
    public static int center(int cell) { return cell * 32 - 185; }

    public static int cells(String shape) {
        return switch (shape) { case "1x1" -> 1; case "1x2" -> 2; case "1x3", "L" -> 3; default -> 4; };
    }

    /**
     * Placement of a room bigger than one cell, or null if these cells can't be that shape. One cell rooms look the
     * same every way round, so their turn has to be read from the blue terracotta in their corner instead.
     */
    public static Placement place(String shape, List<int[]> cells) {
        if (cells.size() != cells(shape) || cells.size() < 2) return null;
        int minX = 9, minZ = 9, maxX = -1, maxZ = -1;
        for (int[] c : cells) {
            minX = Math.min(minX, c[0]); maxX = Math.max(maxX, c[0]);
            minZ = Math.min(minZ, c[1]); maxZ = Math.max(maxZ, c[1]);
        }
        int w = maxX - minX + 1, h = maxZ - minZ + 1;
        if (shape.equals("L")) {
            if (w != 2 || h != 2) return null;
            if (!has(cells, maxX, minZ)) return at(Turn.SOUTH, minX, minZ);
            if (!has(cells, maxX, maxZ)) return at(Turn.WEST, maxX, minZ);
            if (!has(cells, minX, maxZ)) return at(Turn.NORTH, maxX, maxZ);
            return at(Turn.EAST, minX, maxZ);
        }
        if (shape.equals("2x2")) return w == 2 && h == 2 ? at(Turn.SOUTH, minX, minZ) : null;
        if (h == 1 && w == cells.size()) return at(Turn.SOUTH, minX, minZ);
        if (w == 1 && h == cells.size()) return at(Turn.WEST, minX, minZ);
        return null;
    }

    public static Placement at(Turn t, int cellX, int cellZ) {
        return new Placement(t, center(cellX) + t.dx, center(cellZ) + t.dz);
    }

    private static boolean has(List<int[]> cells, int x, int z) {
        for (int[] c : cells) if (c[0] == x && c[1] == z) return true;
        return false;
    }
}
