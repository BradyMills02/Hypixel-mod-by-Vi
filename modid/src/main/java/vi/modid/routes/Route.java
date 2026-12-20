package vi.modid.routes;

import java.util.ArrayList;
import java.util.List;

/** One saved route: an ordered list of points on one island. Stored as JSON by RoutesFeature. */
public final class Route {
    public static final class Point {
        public int x, y, z;
        public String label; // may be null; the point's number is shown instead
        public Point() {}
        public Point(int x, int y, int z, String label) { this.x = x; this.y = y; this.z = z; this.label = label; }
    }

    public String name;
    /** Island key (SkyBlockLocation.islandKey) the route was made or imported on. The route only shows there. */
    public String island;
    public List<Point> points = new ArrayList<>();

    public Route() {}
    public Route(String name, String island) { this.name = name; this.island = island; }
}
