package vi.modid.crystalhollows;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.PriorityQueue;

/**
 * A* over the blocks the client has loaded: walk, step or jump up one block, or drop down. It never mines, so
 * solid rock is a wall. Runs for a few milliseconds per tick on the game thread. When the goal is out of reach
 * (unloaded or walled off) the result is the way to the reachable spot closest to it.
 */
final class PathFinder {
    private static final int MAX_NODES = 60_000, MAX_DROP = 12;

    private record Node(BlockPos pos, Node parent, double cost, double score) {}

    record Result(List<Vec3> points, boolean reachedGoal, int searched) {}

    private final Level level;
    private final BlockPos goal;
    private final PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.score, b.score));
    private final HashMap<BlockPos, Double> best = new HashMap<>();
    private Node closest;
    private double closestDist;
    private int searched;

    PathFinder(Level level, BlockPos from, BlockPos goal) {
        this.level = level;
        this.goal = goal;
        BlockPos start = from;
        for (int i = 0; i < MAX_DROP && !standable(start); i++) start = start.below(); // player may be mid-jump
        if (!standable(start)) start = from;
        closest = new Node(start, null, 0, distance(start));
        closestDist = distance(start);
        open.add(closest);
        best.put(start, 0.0);
    }

    /** Searches for up to this long; returns null while still working. */
    Result step(long nanos) {
        long stop = System.nanoTime() + nanos;
        for (int n = 0; n == 0 || n % 64 != 0 || System.nanoTime() < stop; n++) {
            Node node = open.poll();
            if (node == null || searched >= MAX_NODES) return result(closest, false);
            if (node.cost > best.get(node.pos)) continue;
            searched++;
            double d = distance(node.pos);
            if (d < closestDist) { closest = node; closestDist = d; }
            if (d <= 3) return result(node, true);
            expand(node);
        }
        return null;
    }

    private void expand(Node node) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                BlockPos flat = node.pos.offset(dx, 0, dz);
                if (!level.getChunkSource().hasChunk(flat.getX() >> 4, flat.getZ() >> 4)) continue;
                boolean diagonal = dx != 0 && dz != 0;
                // no cutting corners through walls
                if (diagonal && (!clear(node.pos.offset(dx, 0, 0)) || !clear(node.pos.offset(0, 0, dz)))) continue;
                double step = diagonal ? 1.414 : 1;
                if (standable(flat)) {
                    add(node, flat, step);
                } else if (!diagonal && standable(flat.above()) && passable(node.pos.above(2))) {
                    add(node, flat.above(), step + 0.6); // jump
                } else if (clear(flat)) {
                    BlockPos down = flat;
                    for (int fall = 1; fall <= MAX_DROP; fall++) {
                        down = down.below();
                        if (standable(down)) { add(node, down, step + fall * 0.3); break; }
                        if (!passable(down)) break;
                    }
                }
            }
        }
    }

    private void add(Node from, BlockPos pos, double step) {
        double cost = from.cost + step + wallPenalty(pos);
        Double known = best.get(pos);
        if (known != null && known <= cost) return;
        best.put(pos, cost);
        open.add(new Node(pos, from, cost, cost + distance(pos) * 1.2));
    }

    private double distance(BlockPos p) {
        return Math.sqrt(p.distSqr(goal));
    }

    private boolean clear(BlockPos feet) {
        return passable(feet) && passable(feet.above());
    }

    private boolean standable(BlockPos feet) {
        if (!clear(feet)) return false;
        BlockState at = level.getBlockState(feet), below = level.getBlockState(feet.below());
        if (at.getFluidState().is(FluidTags.WATER) || below.getFluidState().is(FluidTags.WATER)) return true;
        if (!at.getCollisionShape(level, feet).isEmpty()) return true; // on a slab or carpet
        return !below.getCollisionShape(level, feet.below()).isEmpty();
    }

    /** Room for the player's body: air, plants, water, or something no taller than a slab. */
    private boolean passable(BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (s.getFluidState().is(FluidTags.LAVA)) return false;
        VoxelShape shape = s.getCollisionShape(level, p);
        return shape.isEmpty() || shape.bounds().maxY <= 0.5;
    }

    private Result result(Node end, boolean reached) {
        List<BlockPos> blocks = new ArrayList<>();
        for (Node n = end; n != null; n = n.parent) blocks.add(n.pos);
        Collections.reverse(blocks);
        return new Result(resample(roundCorners(shortcut(blocks))), reached, searched);
    }

    private static Vec3 point(BlockPos p) {
        return Vec3.atBottomCenterOf(p).add(0, 0.25, 0);
    }

    /** "String pulling": skips the grid's staircase steps wherever you can walk straight on flat ground. */
    private List<Vec3> shortcut(List<BlockPos> blocks) {
        List<Vec3> out = new ArrayList<>();
        int i = 0;
        out.add(point(blocks.get(0)));
        while (i < blocks.size() - 1) {
            int next = i + 1;
            for (int j = i + 2; j < blocks.size() && j <= i + 40; j++) {
                if (blocks.get(j).getY() != blocks.get(i).getY() || blocks.get(j - 1).getY() != blocks.get(i).getY()) break;
                if (straight(point(blocks.get(i)), point(blocks.get(j)), blocks.get(i).getY())) next = j;
            }
            out.add(point(blocks.get(next)));
            i = next;
        }
        return out;
    }

    /** True if a player-wide strip from a to b is all walkable. */
    private boolean straight(Vec3 a, Vec3 b, int y) {
        double dx = b.x - a.x, dz = b.z - a.z, len = Math.hypot(dx, dz);
        if (len < 1e-3) return true;
        double sx = -dz / len * 0.35, sz = dx / len * 0.35;
        for (double d = 0; d <= len; d += 0.25) {
            double x = a.x + dx * d / len, z = a.z + dz * d / len;
            for (int side = -1; side <= 1; side++) {
                if (!standable(BlockPos.containing(x + sx * side, y, z + sz * side))) return false;
            }
        }
        return true;
    }

    /** Replaces each sharp corner with a short curve. */
    private static List<Vec3> roundCorners(List<Vec3> in) {
        if (in.size() < 3) return in;
        List<Vec3> out = new ArrayList<>();
        out.add(in.get(0));
        for (int i = 1; i + 1 < in.size(); i++) {
            Vec3 corner = in.get(i);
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
    private static List<Vec3> resample(List<Vec3> in) {
        List<Vec3> out = new ArrayList<>();
        out.add(in.get(0));
        for (int i = 1; i < in.size(); i++) {
            Vec3 a = in.get(i - 1), b = in.get(i);
            int pieces = (int) Math.ceil(a.distanceTo(b) * 2);
            for (int k = 1; k <= pieces; k++) out.add(a.lerp(b, (double) k / pieces));
        }
        return out;
    }

    /** Extra cost for squeezing along walls, so the line prefers the middle of a tunnel. */
    private double wallPenalty(BlockPos p) {
        double cost = 0;
        if (!passable(p.north())) cost += 0.2;
        if (!passable(p.south())) cost += 0.2;
        if (!passable(p.east())) cost += 0.2;
        if (!passable(p.west())) cost += 0.2;
        return cost;
    }
}
