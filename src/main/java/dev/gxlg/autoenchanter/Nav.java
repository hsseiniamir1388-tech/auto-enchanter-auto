package dev.gxlg.autoenchanter;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Small A* over the blocks around the player, used only when the direct way is blocked: it finds a row of
 * floor spots that leads around walls, hops up single blocks and drops down again. No doors, no ladders.
 */
final class Nav {
    private Nav() {}

    private static final int MAX_NODES = 700; // how many spots the search may look at
    private static final int RADIUS = 10;     // how far from the player it may look
    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[] DROP = {0, 1, -1, -2, -3};

    private record Node(int x, int y, int z) {}

    private static List<BlockPos> path = new ArrayList<>();
    private static int at = 0;
    private static double goalX = Double.NaN, goalZ = Double.NaN, goalReach = 0;
    private static double wpBest = Double.MAX_VALUE;
    private static int wpStuck = 0;
    private static boolean done = false;

    static boolean sameGoal(double x, double z, double reach) {
        return Math.abs(x - goalX) < 0.05 && Math.abs(z - goalZ) < 0.05 && Math.abs(reach - goalReach) < 0.01;
    }

    static void setGoal(double x, double z, double reach) {
        goalX = x; goalZ = z; goalReach = reach;
    }

    static boolean active() { return at < path.size(); }

    /** The last planned path was walked to its end (not dropped). */
    static boolean finished() { return done; }

    /** A new row of spots to walk to. Empty = no way found. */
    static void plan(MinecraftClient c, ClientPlayerEntity p, double tx, double tz, double reach) {
        path = route(c, p, tx, tz, reach);
        at = 0;
        wpBest = Double.MAX_VALUE;
        wpStuck = 0;
        done = false;
    }

    static void drop() {
        path = new ArrayList<>();
        at = 0;
        wpBest = Double.MAX_VALUE;
        wpStuck = 0;
        done = false;
    }

    /** The spot being walked to right now; null when the path is done. */
    static BlockPos current() {
        return at < path.size() ? path.get(at) : null;
    }

    /** The spot k steps after the current one; null when the path has no such spot. */
    static BlockPos ahead(int k) {
        return at + k < path.size() ? path.get(at + k) : null;
    }

    static void next() {
        at++;
        wpBest = Double.MAX_VALUE;
        wpStuck = 0;
        if (at >= path.size()) done = true;
    }

    /** Call every tick while walking to a spot: a spot that cannot be reached for too long makes the path give up. */
    static boolean stuck(ClientPlayerEntity p) {
        BlockPos wp = current();
        if (wp == null) return true;
        double d = Math.hypot(wp.getX() + 0.5 - p.getX(), wp.getZ() + 0.5 - p.getZ());
        if (d < wpBest - 0.03) { wpBest = d; wpStuck = 0; }
        else if (++wpStuck > 80) return true; // a hop needs a few tries: give it about four seconds
        return false;
    }

    private static boolean free(MinecraftClient c, int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        return c.world.getBlockState(pos).getCollisionShape(c.world, pos).isEmpty();
    }

    /** Can a player stand in this block column: two free blocks for feet and head, something solid below. */
    private static boolean stand(MinecraftClient c, int x, int y, int z) {
        BlockPos below = new BlockPos(x, y - 1, z);
        return free(c, x, y, z) && free(c, x, y + 1, z) && !c.world.getBlockState(below).getCollisionShape(c.world, below).isEmpty();
    }

    private static boolean reached(Node n, double tx, double tz, double reach) {
        return Math.hypot(n.x + 0.5 - tx, n.z + 0.5 - tz) <= reach;
    }

    private static double h(int x, int z, double tx, double tz) {
        return Math.hypot(x + 0.5 - tx, z + 0.5 - tz);
    }

    private static List<BlockPos> route(MinecraftClient c, ClientPlayerEntity p, double tx, double tz, double reach) {
        int sx = (int) Math.floor(p.getX()), sy = (int) Math.floor(p.getY() + 0.05), sz = (int) Math.floor(p.getZ());
        if (!stand(c, sx, sy, sz) && stand(c, sx, sy - 1, sz)) sy -= 1;
        if (reached(new Node(sx, sy, sz), tx, tz, reach)) return new ArrayList<>();

        Node start = new Node(sx, sy, sz);
        Map<Node, Double> g = new HashMap<>();
        Map<Node, Node> from = new HashMap<>();
        PriorityQueue<Object[]> open = new PriorityQueue<>((a, b) -> Double.compare((double) a[1], (double) b[1]));
        g.put(start, 0.0);
        open.add(new Object[]{start, h(sx, sz, tx, tz), 0.0});
        Node goal = null;
        int looked = 0; // spots that were expanded, the limit keeps the game smooth
        while (!open.isEmpty() && looked < MAX_NODES) {
            Object[] top = open.poll();
            Node cur = (Node) top[0];
            double gc = (double) top[2];
            if (gc > g.getOrDefault(cur, Double.MAX_VALUE) + 1.0E-9) continue; // an older, worse entry
            if (reached(cur, tx, tz, reach)) { goal = cur; break; }
            looked++;
            for (int[] dir : DIRS) {
                int nx = cur.x + dir[0], nz = cur.z + dir[1];
                if (Math.abs(nx - sx) > RADIUS || Math.abs(nz - sz) > RADIUS) continue;
                for (int d : DROP) {
                    int ny = cur.y + d;
                    if (d == 1 && !free(c, cur.x, cur.y + 2, cur.z)) continue; // no room above the head to hop
                    if (!stand(c, nx, ny, nz)) continue;
                    if (d < 0) { // dropping: the blocks in between have to be free too
                        boolean ok = true;
                        for (int y = ny + 1; y <= cur.y + 1; y++) if (!free(c, nx, y, nz)) ok = false;
                        if (!ok) continue;
                    }
                    if (d == 1 && !free(c, nx, ny + 1, nz)) continue;
                    Node next = new Node(nx, ny, nz);
                    double ng = gc + (d == 0 ? 1.0 : d > 0 ? 1.7 : 1.5);
                    if (ng >= g.getOrDefault(next, Double.MAX_VALUE)) continue;
                    g.put(next, ng);
                    from.put(next, cur);
                    open.add(new Object[]{next, ng + h(nx, nz, tx, tz), ng});
                    break; // only the nearest usable height for this direction
                }
            }
        }
        List<BlockPos> out = new ArrayList<>();
        if (goal == null) return out;
        for (Node n = goal; n != null && !n.equals(start); n = from.get(n)) out.add(new BlockPos(n.x, n.y, n.z));
        Collections.reverse(out);
        return out;
    }
}
