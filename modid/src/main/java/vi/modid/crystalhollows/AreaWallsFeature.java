package vi.modid.crystalhollows;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.render.WorldRender;

/**
 * See-through coloured walls on the borders between the Crystal Hollows areas, in the colour of the area behind them.
 * Blocks hide them like anything else, so they show nothing about what is inside the rock.
 */
public class AreaWallsFeature extends Feature {
    private static final double NAME_AT = 24;
    private static final double REACH = 64, UP = 40, DOWN = 32;

    public final Setting.Bool nucleus = add(new Setting.Bool("nucleus", "Walls Around The Nucleus", true));
    public final Setting.Bool names = add(new Setting.Bool("names", "Area Names In The Nucleus", true));
    public final Setting.Slider strength = add(new Setting.Slider("strength", "Wall Strength (%)", 25, 5, 80, 5));

    private final CrystalHollowsState state;

    public AreaWallsFeature(CrystalHollowsState state) {
        super("hollows_walls", "Crystal Hollows Area Walls",
                "Coloured see-through walls where one Crystal Hollows area ends and the next begins.", Category.MINING);
        this.state = state;
        WorldRender.register(this::render);
    }

    private interface Side { HollowsZone at(double along); }

    private void render(WorldRender.Frame frame) {
        var player = Minecraft.getInstance().player;
        if (!isEnabled() || player == null || !state.inCrystalHollows()) return;
        Vec3 p = frame.cameraPos();
        WorldRender.Frame f = frame.occluded();
        double heat = HollowsZone.HEAT, m = HollowsZone.MIDDLE;
        boolean below = p.y < heat;
        if (Math.abs(p.y - heat) < DOWN) floor(f, p, below);
        if (below) return; // the Magma Fields are one area, only the ceiling is a border

        double y0 = Math.max(heat, p.y - DOWN), y1 = Math.min(HollowsZone.TOP, p.y + UP);
        double cx0 = HollowsZone.CORE_X0, cx1 = HollowsZone.CORE_X1, cz0 = HollowsZone.CORE_Z0, cz1 = HollowsZone.CORE_Z1;
        boolean inCore = HollowsZone.at(p.x, p.y, p.z) == HollowsZone.NUCLEUS;
        if (!inCore) {
            Side acrossX = z -> HollowsZone.quarter(p.x < m ? m + 1 : m - 1, z), acrossZ = x -> HollowsZone.quarter(x, p.z < m ? m + 1 : m - 1);
            wall(f, p, true, m, HollowsZone.MIN, cz0, y0, y1, acrossX);
            wall(f, p, true, m, cz1, HollowsZone.MAX, y0, y1, acrossX);
            wall(f, p, false, m, HollowsZone.MIN, cx0, y0, y1, acrossZ);
            wall(f, p, false, m, cx1, HollowsZone.MAX, y0, y1, acrossZ);
        }
        if (nucleus.get()) {
            coreFace(f, p, true, cx0, cz0, cz1, y0, y1, inCore);
            coreFace(f, p, true, cx1, cz0, cz1, y0, y1, inCore);
            coreFace(f, p, false, cz0, cx0, cx1, y0, y1, inCore);
            coreFace(f, p, false, cz1, cx0, cx1, y0, y1, inCore);
        }
        if (inCore && names.get()) {
            for (double x : new double[]{cx0 + 8, cx1 - 8}) for (double z : new double[]{cz0 + 8, cz1 - 8}) {
                HollowsZone q = HollowsZone.quarter(x, z);
                Vec3 to = new Vec3(x - p.x, 0, z - p.z);
                if (to.length() > NAME_AT) to = to.scale(NAME_AT / to.length()); // closer, so it is big enough to read
                frame.label(q.label, p.add(to).add(0, 3, 0), 4, q.color);
            }
        }
    }

    /** One side of the nucleus box: from inside it has the colours of the areas behind it, from outside its own. */
    private void coreFace(WorldRender.Frame f, Vec3 p, boolean alongZ, double at, double from, double to, double y0, double y1, boolean inCore) {
        double beyond = at < HollowsZone.MIDDLE ? at - 1 : at + 1;
        wall(f, p, alongZ, at, from, to, y0, y1, !inCore ? s -> HollowsZone.NUCLEUS
                : alongZ ? z -> HollowsZone.quarter(beyond, z) : x -> HollowsZone.quarter(x, beyond));
    }

    /** An upright wall at x = at running along z (alongZ), or at z = at running along x, cut to what is near you. */
    private void wall(WorldRender.Frame f, Vec3 p, boolean alongZ, double at, double from, double to, double y0, double y1, Side side) {
        double off = Math.abs((alongZ ? p.x : p.z) - at), here = alongZ ? p.z : p.x;
        double a = Math.max(from, here - REACH), b = Math.min(to, here + REACH);
        if (off > REACH || a >= b || y0 >= y1) return;
        double m = HollowsZone.MIDDLE;
        if (a < m && b > m) { // the area behind it changes in the middle
            piece(f, alongZ, at, a, m, y0, y1, side.at(m - 1));
            piece(f, alongZ, at, m, b, y0, y1, side.at(m + 1));
        } else piece(f, alongZ, at, a, b, y0, y1, side.at((a + b) / 2));
    }

    private void piece(WorldRender.Frame f, boolean alongZ, double at, double a, double b, double y0, double y1, HollowsZone zone) {
        int c = tint(zone);
        if (alongZ) f.quad(new Vec3(at, y0, a), new Vec3(at, y0, b), new Vec3(at, y1, b), new Vec3(at, y1, a), c);
        else f.quad(new Vec3(a, y0, at), new Vec3(b, y0, at), new Vec3(b, y1, at), new Vec3(a, y1, at), c);
    }

    private void floor(WorldRender.Frame f, Vec3 p, boolean below) {
        double x0 = Math.max(HollowsZone.MIN, p.x - REACH), x1 = Math.min(HollowsZone.MAX, p.x + REACH);
        double z0 = Math.max(HollowsZone.MIN, p.z - REACH), z1 = Math.min(HollowsZone.MAX, p.z + REACH), m = HollowsZone.MIDDLE;
        if (!below) { flat(f, x0, z0, x1, z1, HollowsZone.MAGMA); return; }
        flat(f, x0, z0, Math.min(x1, m), Math.min(z1, m), HollowsZone.JUNGLE);
        flat(f, Math.max(x0, m), z0, x1, Math.min(z1, m), HollowsZone.MITHRIL);
        flat(f, x0, Math.max(z0, m), Math.min(x1, m), z1, HollowsZone.GOBLIN);
        flat(f, Math.max(x0, m), Math.max(z0, m), x1, z1, HollowsZone.PRECURSOR);
    }

    private void flat(WorldRender.Frame f, double x0, double z0, double x1, double z1, HollowsZone zone) {
        if (x0 >= x1 || z0 >= z1) return;
        double y = HollowsZone.HEAT;
        f.quad(new Vec3(x0, y, z0), new Vec3(x1, y, z0), new Vec3(x1, y, z1), new Vec3(x0, y, z1), tint(zone));
    }

    private int tint(HollowsZone zone) {
        return zone.color & 0xFFFFFF | (int) Math.round(strength.get() * 2.55) << 24;
    }
}
