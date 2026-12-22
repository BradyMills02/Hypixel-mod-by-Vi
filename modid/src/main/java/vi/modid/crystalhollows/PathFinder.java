package vi.modid.crystalhollows;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * A* over the blocks the client has loaded. Every spot has a real floor height, so stairs and slabs are floors the
 * line goes up and down. Walking and jumping one block are always allowed. With teleport on (AOTV / Etherwarp) the
 * path may also go several blocks up through clear air and fall much further, at a cost. Solid rock is a wall, except
 * on a mining route, where a two high tunnel may be dug at a high cost per block. Runs for a few milliseconds per tick on the game thread. When the goal is out of reach (unloaded
 * or walled off) the result is the way to the reachable spot closest to it.
 */
final class PathFinder {
    private static final int MAX_NODES = 60_000, MAX_MINING_NODES = 150_000, WALK_DROP = 12, TELEPORT_DROP = 40, TELEPORT_UP = 8;
    /** Highest rise without jumping, highest rise with a jump, and the player's height. */
    private static final double STEP = 0.6, JUMP = 1.25, HEIGHT = 1.8;
    /** What breaking one block costs, in blocks of walking: a tunnel must save a lot before it is worth digging. */
    private static final double DIG_COST = 3.5; // walking is preferred; digging has to save a good distance
    /** No mining this close (sideways) to the spot given as out of bounds, which keeps the tunnel out of the temple. */
    private static final double KEEP_OUT = 48;

    /** A feet block and the height of the floor in it. */
    private record Node(BlockPos pos, double h, boolean stair, boolean dug, boolean hop, Node parent, double cost,
                        double score) {}

    /** {@code dig} holds the blocks along the way where something has to be mined first. */
    record Result(List<Vec3> points, boolean reachedGoal, int searched, Set<BlockPos> dig) {}

    private final Level level;
    private final BlockPos goal;
    private final boolean teleport, mine;
    private final BlockPos keepOut; // no mining around here, or null
    private final double near; // this close to the goal counts as there
    private final PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.score, b.score));
    private final HashMap<BlockPos, Double> best = new HashMap<>();
    private Node closest;
    private double closestDist;
    private int searched;

    PathFinder(Level level, BlockPos from, double feetY, BlockPos goal, boolean teleport, double near, boolean mine,
               BlockPos keepOut) {
        this.mine = mine;
        this.keepOut = keepOut;
        this.level = level;
        this.goal = goal;
        this.teleport = teleport;
        this.near = near;
        BlockPos start = from;
        BlockPos up = from.above();
        if (Double.isNaN(floor(from)) && floor(up) <= feetY + STEP) start = up; // standing on a nearly full block
        for (int i = 0; i < TELEPORT_DROP && Double.isNaN(floor(start)); i++) start = start.below(); // mid-air
        double h = floor(start);
        if (Double.isNaN(h)) { start = from; h = from.getY(); }
        closest = new Node(start, h, isStair(start), false, false, null, 0, distance(start));
        closestDist = distance(start);
        open.add(closest);
        best.put(start, 0.0);
    }

    /** Searches for up to this long; returns null while still working. */
    Result step(long nanos) {
        long stop = System.nanoTime() + nanos;
        for (int n = 0; n == 0 || n % 64 != 0 || System.nanoTime() < stop; n++) {
            Node node = open.poll();
            if (node == null || searched >= (mine ? MAX_MINING_NODES : MAX_NODES)) return result(closest, false);
            if (node.cost > best.get(node.pos)) continue;
            searched++;
            double d = distance(node.pos);
            if (d < closestDist) { closest = node; closestDist = d; }
            if (d <= near) return result(node, true);
            expand(node);
        }
        return null;
    }

    /** The way to the closest spot found so far, while the search is still going. */
    Result partial() {
        return result(closest, false, false);
    }

    private void expand(Node node) {
        // every other column is enough to find the hops, and keeps the search quick
        if (teleport && (node.pos.getX() + node.pos.getZ() & 1) == 0) hop(node);
        int x = node.pos.getX(), y = node.pos.getY(), z = node.pos.getZ();
        double h = node.h;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                int nx = x + dx, nz = z + dz;
                if (!level.getChunkSource().hasChunk(nx >> 4, nz >> 4)) continue;
                boolean diagonal = dx != 0 && dz != 0;
                double step = diagonal ? 1.414 : 1;
                boolean walked = false;
                for (int cy : new int[]{y, y + 1, y - 1}) {
                    BlockPos to = new BlockPos(nx, cy, nz);
                    double h2 = floor(to), dh = h2 - h;
                    if (Double.isNaN(h2) || Math.abs(dh) > JUMP) continue;
                    walked = true;
                    double top = Math.max(h, h2);
                    // no cutting corners through walls
                    if (diagonal && (!body(x + dx, z, top) || !body(x, z + dz, top))) break;
                    boolean stair = isStair(to);
                    double extra = 0;
                    if (dh > STEP) {
                        if (diagonal || !free(x, z, h + HEIGHT, h2 + HEIGHT)) break;
                        extra = stair && node.stair ? 0.2 : 0.6; // jump, unless it is just the next stair
                    } else if (dh < -STEP) {
                        if (!free(nx, nz, h2 + HEIGHT, h + HEIGHT)) break;
                        extra = 0.2;
                    }
                    add(node, to, h2, stair, false, step + extra);
                    break;
                }
                if (diagonal && (!body(x + dx, z, h) || !body(x, z + dz, h))) continue;
                if (!walked && body(nx, nz, h)) drop(node, nx, nz, step);
                if (teleport && !diagonal) climb(node, nx, nz, step);
                if (mine && !diagonal) for (int dy = -1; dy <= 1; dy++) dig(node, nx, y + dy, nz);
            }
        }
    }

    /** Stepping off a ledge into the column next door. */
    private void drop(Node node, int nx, int nz, double step) {
        int y = node.pos.getY(), limit = teleport ? TELEPORT_DROP : WALK_DROP;
        for (int cy = y - 1; cy >= y - limit; cy--) {
            BlockPos to = new BlockPos(nx, cy, nz);
            double h2 = floor(to);
            if (!Double.isNaN(h2)) {
                double fall = node.h - h2;
                add(node, to, h2, isStair(to), false, step + (teleport ? 0.5 + fall * 0.2 : fall * 0.3));
                return;
            }
            if (!free(nx, nz, cy, cy + 1)) return;
        }
    }

    /** Teleporting up onto a ledge: needs clear air above us and room to stand up there. */
    private void climb(Node node, int nx, int nz, double step) {
        int x = node.pos.getX(), y = node.pos.getY(), z = node.pos.getZ();
        for (int k = 1; k <= TELEPORT_UP; k++) {
            if (!free(x, z, node.h + HEIGHT, y + k + 0.8)) return;
            BlockPos to = new BlockPos(nx, y + k, nz);
            double h2 = floor(to), rise = h2 - node.h;
            if (Double.isNaN(h2) || rise <= JUMP || rise > TELEPORT_UP) continue;
            if (free(x, z, node.h + HEIGHT, h2 + HEIGHT)) add(node, to, h2, isStair(to), false, step + 1 + rise * 0.5);
            return;
        }
    }

    /**
     * One step of a two high tunnel: level, or a stair up or down. Needs solid ground to stand on, and only counts
     * when something really has to be broken.
     */
    private void dig(Node from, int nx, int ny, int nz) {
        if (Math.abs(ny - from.h) > JUMP) return;
        if (keepOut != null && Math.hypot(nx - keepOut.getX(), nz - keepOut.getZ()) < KEEP_OUT) return;
        BlockPos to = new BlockPos(nx, ny, nz), below = to.below();
        BlockState ground = level.getBlockState(below);
        VoxelShape under = ground.getCollisionShape(level, below);
        if (under.isEmpty() || under.max(Direction.Axis.Y) != 1 || ground.getFluidState().is(FluidTags.LAVA)) return;
        int x = from.pos.getX(), y = from.pos.getY(), z = from.pos.getZ();
        int blocks = sum(toBreak(nx, ny, nz), toBreak(nx, ny + 1, nz));
        if (ny > from.h + STEP) blocks = sum(blocks, toBreak(x, y + 2, z)); // room to jump
        if (ny < from.h - STEP) blocks = sum(blocks, toBreak(nx, ny + 2, nz)); // head room stepping down
        if (blocks > 0) add(from, to, ny, false, true, 1 + blocks * DIG_COST);
    }

    private static int sum(int a, int b) {
        return a < 0 || b < 0 ? -1 : a + b;
    }

    /** 0 if the block is already out of the way, 1 if it can be mined, -1 if it must be left alone. */
    private int toBreak(int x, int y, int z) {
        BlockPos p = new BlockPos(x, y, z);
        BlockState s = level.getBlockState(p);
        if (s.getFluidState().is(FluidTags.LAVA)) return -1;
        if (s.getCollisionShape(level, p).isEmpty()) return 0;
        if (s.getDestroySpeed(level, p) < 0) return -1; // bedrock and other unbreakable blocks
        for (Direction d : Direction.values()) { // breaking this would let lava in
            if (level.getBlockState(p.relative(d)).getFluidState().is(FluidTags.LAVA)) return -1;
        }
        return 1;
    }

    private void add(Node from, BlockPos pos, double h, boolean stair, boolean dug, double step) {
        double cost = from.cost + step + wallPenalty(pos, h);
        Double known = best.get(pos);
        if (known != null && known <= cost) return;
        best.put(pos, cost);
        open.add(new Node(pos, h, stair, dug, false, from, cost, cost + distance(pos) * 1.2));
    }

    private static final int[][] HOPS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int[] HOP_LENGTHS = {7, 11};

    /**
     * Teleporting across a gap or through open air to a spot you can see. It costs about the same as walking the same
     * distance in a straight line, so it is only picked where walking would mean a detour.
     */
    private void hop(Node node) {
        int x = node.pos.getX(), y = node.pos.getY(), z = node.pos.getZ();
        for (int[] dir : HOPS) {
            for (int length : HOP_LENGTHS) {
                double scale = dir[0] != 0 && dir[1] != 0 ? 0.707 : 1;
                int tx = x + (int) Math.round(dir[0] * length * scale), tz = z + (int) Math.round(dir[1] * length * scale);
                if (!level.getChunkSource().hasChunk(tx >> 4, tz >> 4)) continue;
                for (int cy = y + 4; cy >= y - 6; cy--) {
                    BlockPos to = new BlockPos(tx, cy, tz);
                    double h2 = floor(to);
                    if (Double.isNaN(h2)) continue;
                    if (overGap(x, node.h, z, tx, h2, tz)
                            && inSight(x + 0.5, node.h + 1.6, z + 0.5, tx + 0.5, h2 + 1.6, tz + 0.5)) {
                        addHop(node, to, h2, 7 + length);
                    }
                    break;
                }
            }
        }
    }

    /** Only a real gap is worth a teleport: at least three blocks in a row with nothing to stand on just below. */
    private boolean overGap(int ax, double ah, int az, int bx, double bh, int bz) {
        int steps = Math.max(Math.abs(bx - ax), Math.abs(bz - az)), empty = 0;
        for (int i = 1; i < steps; i++) {
            double t = (double) i / steps;
            int x = (int) Math.floor(ax + 0.5 + (bx - ax) * t), z = (int) Math.floor(az + 0.5 + (bz - az) * t);
            double h = ah + (bh - ah) * t;
            empty = free(x, z, h - 4, h) ? empty + 1 : 0;
            if (empty >= 3) return true;
        }
        return false;
    }

    private boolean inSight(double ax, double ay, double az, double bx, double by, double bz) {
        double len = Math.sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay) + (bz - az) * (bz - az));
        for (double d = 0.5; d < len; d += 0.5) {
            double t = d / len, px = ax + (bx - ax) * t, py = ay + (by - ay) * t, pz = az + (bz - az) * t;
            if (!free((int) Math.floor(px), (int) Math.floor(pz), py - 0.3, py + 0.3)) return false;
        }
        return true;
    }

    private void addHop(Node from, BlockPos pos, double h, double step) {
        double cost = from.cost + step;
        Double known = best.get(pos);
        if (known != null && known <= cost) return;
        best.put(pos, cost);
        open.add(new Node(pos, h, false, false, true, from, cost, cost + distance(pos) * 1.2));
    }

    private double distance(BlockPos p) {
        return Math.sqrt(p.distSqr(goal));
    }

    private boolean isStair(BlockPos p) {
        BlockState s = level.getBlockState(p);
        return s.getBlock() instanceof StairBlock && s.getValue(StairBlock.HALF) == Half.BOTTOM;
    }

    private final HashMap<BlockPos, Double> floors = new HashMap<>(); // one search only, so blocks cannot go stale

    private double floor(BlockPos feet) {
        Double known = floors.get(feet);
        if (known == null) {
            known = readFloor(feet);
            floors.put(feet.immutable(), known);
        }
        return known;
    }

    /**
     * Height the feet are at when standing in this block, or NaN if you cannot stand in it. A stair counts as half
     * way up (the middle of its slope), a bottom slab or carpet as its own top, anything else as the block below.
     */
    private double readFloor(BlockPos feet) {
        BlockState at = level.getBlockState(feet), below = level.getBlockState(feet.below());
        if (at.getFluidState().is(FluidTags.LAVA) || below.getFluidState().is(FluidTags.LAVA)) return Double.NaN;
        int y = feet.getY();
        double h;
        VoxelShape shape = at.getCollisionShape(level, feet);
        if (isStair(feet)) {
            h = y + 0.5;
        } else if (!shape.isEmpty()) {
            if (shape.max(Direction.Axis.Y) > 0.5) return Double.NaN; // solid: you stand above it, not in it
            h = y + shape.max(Direction.Axis.Y);
        } else if (at.getFluidState().is(FluidTags.WATER) || below.getFluidState().is(FluidTags.WATER)) {
            h = y;
        } else {
            VoxelShape under = below.getCollisionShape(level, feet.below());
            if (under.isEmpty() || isStair(feet.below())) return Double.NaN;
            double top = under.max(Direction.Axis.Y);
            if (top <= 0.5 || top > 1) return Double.NaN; // slab (stand in that block) or fence (cannot)
            h = y - 1 + top;
        }
        return free(feet.getX(), feet.getZ(), Math.max(h + STEP, y + 1), h + HEIGHT) ? h : Double.NaN;
    }

    /** Room for the body above a floor at this height (anything low enough to step onto is fine). */
    private boolean body(int x, int z, double h) {
        return free(x, z, h + STEP, h + HEIGHT);
    }

    /** Nothing solid and no lava in this column between these two heights. */
    private boolean free(int x, int z, double from, double to) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = (int) Math.floor(from); y < to - 1e-6; y++) {
            BlockState s = level.getBlockState(p.set(x, y, z));
            if (s.getFluidState().is(FluidTags.LAVA)) return false;
            VoxelShape shape = s.getCollisionShape(level, p);
            if (shape.isEmpty()) continue;
            if (y + shape.min(Direction.Axis.Y) < to - 1e-6 && y + shape.max(Direction.Axis.Y) > from + 1e-6) return false;
        }
        return true;
    }

    private Result result(Node end, boolean reached) {
        return result(end, reached, true);
    }

    /** Partial lines skip the straightening: it is slow and they are replaced within moments. */
    private Result result(Node end, boolean reached, boolean straighten) {
        List<Node> nodes = new ArrayList<>();
        for (Node n = end; n != null; n = n.parent) nodes.add(n);
        Collections.reverse(nodes);
        Set<BlockPos> dig = new HashSet<>();
        for (Node n : nodes) {
            if (!n.dug) continue;
            dig.add(n.pos);
            dig.add(n.pos.above()); // the line bends one block up where a tunnel steps
        }
        Set<Vec3> hops = new HashSet<>(); // both ends of every teleport
        for (int i = 1; i < nodes.size(); i++) {
            if (!nodes.get(i).hop) continue;
            hops.add(point(nodes.get(i - 1)));
            hops.add(point(nodes.get(i)));
        }
        List<Vec3> line = straighten ? shortcut(nodes) : new ArrayList<>(nodes.stream().map(PathFinder::point).toList());
        if (straighten && dig.isEmpty()) line = roundCorners(line, hops); // rounding a tunnel corner would cut into the rock beside it
        return new Result(resample(line, hops), reached, searched, dig);
    }

    private static Vec3 point(Node n) {
        return new Vec3(n.pos.getX() + 0.5, n.h + 0.25, n.pos.getZ() + 0.5);
    }

    /**
     * "String pulling": skips the grid's zigzags wherever you can walk straight on flat ground. Changes of height are
     * kept step by step, so the line follows stairs and never cuts through a ledge.
     */
    private List<Vec3> shortcut(List<Node> nodes) {
        List<Vec3> out = new ArrayList<>();
        int i = 0;
        out.add(point(nodes.get(0)));
        while (i < nodes.size() - 1) {
            int next = i + 1;
            Node a = nodes.get(i);
            int flat = i; // last step at the same height
            while (flat + 1 < nodes.size() && flat < i + 40 && !nodes.get(flat + 1).hop && Math.abs(nodes.get(flat + 1).h - a.h) <= 1e-3) flat++;
            for (int j = flat; j > i + 1; j--) {
                if (straight(point(a), point(nodes.get(j)), a.pos.getY(), a.h)) { next = j; break; }
            }
            Node b = nodes.get(next);
            if (!b.hop) edge(out, a, b);
            out.add(point(b));
            i = next;
        }
        return out;
    }

    /** The extra bend where one height meets another: up first then across, across first then down. */
    private static void edge(List<Vec3> out, Node a, Node b) {
        double dh = b.h - a.h;
        if (Math.abs(dh) <= STEP || a.stair && b.stair && Math.abs(dh) <= JUMP) return;
        Vec3 from = point(a), to = point(b);
        double y = Math.max(from.y, to.y);
        if (Math.abs(dh) <= JUMP) out.add(new Vec3((from.x + to.x) / 2, y, (from.z + to.z) / 2));
        else if (dh > 0) out.add(new Vec3(from.x, y, from.z));
        else out.add(new Vec3(to.x, y, to.z));
    }

    /** True if a player-wide strip from a to b is all floor at the same height. */
    private boolean straight(Vec3 a, Vec3 b, int y, double h) {
        double dx = b.x - a.x, dz = b.z - a.z, len = Math.hypot(dx, dz);
        if (len < 1e-3) return true;
        double sx = -dz / len * 0.35, sz = dx / len * 0.35;
        for (double d = 0; d <= len; d += 0.25) {
            double x = a.x + dx * d / len, z = a.z + dz * d / len;
            for (int side = -1; side <= 1; side++) {
                double there = floor(BlockPos.containing(x + sx * side, y, z + sz * side));
                if (!(Math.abs(there - h) < 1e-3)) return false;
            }
        }
        return true;
    }

    /** Replaces each sharp corner on flat ground with a short curve. */
    private static List<Vec3> roundCorners(List<Vec3> in, Set<Vec3> hops) {
        if (in.size() < 3) return in;
        List<Vec3> out = new ArrayList<>();
        out.add(in.get(0));
        for (int i = 1; i + 1 < in.size(); i++) {
            Vec3 corner = in.get(i);
            if (hops.contains(corner) || Math.abs(in.get(i - 1).y - corner.y) > 1e-3 || Math.abs(in.get(i + 1).y - corner.y) > 1e-3) {
                out.add(corner);
                continue;
            }
            Vec3 from = towards(corner, in.get(i - 1)), to = towards(corner, in.get(i + 1));
            for (int k = 0; k <= 6; k++) {
                double t = k / 6.0;
                out.add(from.lerp(corner, t).lerp(corner.lerp(to, t), t));
            }
        }
        out.add(in.get(in.size() - 1));
        return out;
    }

    /** A point up to 1.2 blocks from the corner, never past the middle of that stretch. */
    private static Vec3 towards(Vec3 corner, Vec3 other) {
        double len = corner.distanceTo(other);
        return len < 1e-3 ? corner : corner.lerp(other, Math.min(1.2, len / 2) / len);
    }

    /** Points no more than half a block apart, so the line can be trimmed behind the player. */
    private static List<Vec3> resample(List<Vec3> in, Set<Vec3> hops) {
        List<Vec3> out = new ArrayList<>();
        out.add(in.get(0));
        for (int i = 1; i < in.size(); i++) {
            Vec3 a = in.get(i - 1), b = in.get(i);
            int pieces = hops.contains(a) && hops.contains(b) && a.distanceTo(b) > 3
                    ? 1 : (int) Math.ceil(a.distanceTo(b) * 2);
            for (int k = 1; k <= pieces; k++) out.add(a.lerp(b, (double) k / pieces));
        }
        return out;
    }

    /** Extra cost for squeezing along walls, so the line prefers the middle of a tunnel. */
    private double wallPenalty(BlockPos p, double h) {
        double cost = 0;
        if (!body(p.getX() + 1, p.getZ(), h)) cost += 0.2;
        if (!body(p.getX() - 1, p.getZ(), h)) cost += 0.2;
        if (!body(p.getX(), p.getZ() + 1, h)) cost += 0.2;
        if (!body(p.getX(), p.getZ() - 1, h)) cost += 0.2;
        return cost;
    }
}
