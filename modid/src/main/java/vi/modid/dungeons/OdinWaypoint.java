package vi.modid.dungeons;

/** One dungeon waypoint: a block measured from its room's corner, and the box to draw inside that block. secret: it goes away once taken. */
public record OdinWaypoint(int x, int y, int z, int argb, boolean filled,
                           double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                           String title, boolean secret) {}
