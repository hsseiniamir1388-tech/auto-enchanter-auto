package dev.gxlg.autoenchanter;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** Straight-line walking on a flat floor. Stops at ledges and when something is in the way. */
public final class Walk {
    private Walk() {}

    /** Where Auto set was pressed: anvil and lever are in reach from here. */
    private static Vec3d home = null;
    private static double best = Double.MAX_VALUE;
    private static int noProgress = 0;
    private static double lastX = Double.NaN, lastZ = Double.NaN, offX = 0, offZ = 0;

    static void setHome(ClientPlayerEntity p) {
        home = new Vec3d(p.getX(), p.getY(), p.getZ());
    }

    static void setHome(Vec3d spot) {
        home = spot;
        resetFailures();
    }

    /** Forget goals that failed before, so a new run can try them again. */
    static void resetFailures() {
        failedX = Double.NaN;
        failedZ = Double.NaN;
        failedReach = 0;
    }

    static Vec3d home() { return home; }

    private static java.nio.file.Path file() {
        return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("auto-enchanter-spot.txt");
    }

    private static double[] readSpot() {
        try {
            String[] w = java.nio.file.Files.readString(file()).trim().split("\\s+");
            if (w.length < 6) return null;
            double[] v = new double[6];
            for (int i = 0; i < 6; i++) v[i] = Double.parseDouble(w[i]);
            return v;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean atSavedAnvil(ClientPlayerEntity p, double[] v) {
        return p.getEyePos().squaredDistanceTo(new Vec3d(Math.floor(v[3]) + 0.5, Math.floor(v[4]) + 0.5, Math.floor(v[5]) + 0.5)) <= 4.5 * 4.5;
    }

    /** Standing spot of an earlier session, if the player is still at that anvil. */
    static Vec3d savedSpot(ClientPlayerEntity p) {
        double[] v = readSpot();
        return v != null && atSavedAnvil(p, v) ? new Vec3d(v[0], v[1], v[2]) : null;
    }

    /** Anvil block of an earlier session, if the player is still within reach of it. */
    static BlockPos savedAnvil(ClientPlayerEntity p) {
        double[] v = readSpot();
        return v != null && atSavedAnvil(p, v) ? new BlockPos((int) Math.floor(v[3]), (int) Math.floor(v[4]), (int) Math.floor(v[5])) : null;
    }

    /** Remember the standing spot and the anvil, so the next session finds the station again. */
    static void remember(Vec3d spot, BlockPos anvil) {
        if (spot == null || anvil == null) return;
        try {
            java.nio.file.Files.writeString(file(), spot.x + " " + spot.y + " " + spot.z + " " + anvil.getX() + " " + anvil.getY() + " " + anvil.getZ());
        } catch (Exception ignored) {
            // it just will not be remembered after a restart
        }
    }

    static void stop() {
        MinecraftClient c = MinecraftClient.getInstance();
        c.options.forwardKey.setPressed(false);
        c.options.jumpKey.setPressed(false);
        Nav.drop();
        yieldTicks = 0;
        best = Double.MAX_VALUE;
        noProgress = 0;
    }

    private static boolean empty(MinecraftClient c, BlockPos pos) {
        return c.world.getBlockState(pos).getCollisionShape(c.world, pos).isEmpty();
    }

    private static double failedX = Double.NaN, failedZ = Double.NaN, failedReach = 0;
    private static long failedAt = 0; // a goal that had no way is only remembered for a few seconds (the way may open up)
    private static final long FAILED_MEMORY_MS = 8000;
    private static int yieldTicks = 0;

    /** Someone stands right in front of the next step: wait a moment, push through only if they stay put. */
    private static boolean someoneAhead(MinecraftClient c, ClientPlayerEntity p, double dx, double dz) {
        double d = Math.hypot(dx, dz);
        if (d < 0.01) return false;
        double ax = dx / d * 0.8, az = dz / d * 0.8;
        var box = p.getBoundingBox().offset(ax, 0, az).expand(0.05, 0.1, 0.05);
        boolean found = !c.world.getEntitiesByClass(net.minecraft.entity.LivingEntity.class, box, e -> e != p && e.isAlive() && !e.isSpectator()).isEmpty();
        if (!found) { yieldTicks = 0; return false; }
        return ++yieldTicks < 24;
    }

    /** One tick of walking toward (x, z). False = no way to go on; the keys are released. */
    static boolean step(MinecraftClient c, ClientPlayerEntity p, double x, double z) {
        return step(c, p, x, z, 0.8);
    }

    /** One tick of walking toward (x, z), close enough to use the block there (reach = horizontal distance). */
    static boolean step(MinecraftClient c, ClientPlayerEntity p, double x, double z, double reach) {
        if (failedX == x && failedZ == z && failedReach == reach && System.currentTimeMillis() - failedAt < FAILED_MEMORY_MS) { // known to be out of reach
            c.options.forwardKey.setPressed(false);
            return false;
        }
        if (!Nav.sameGoal(x, z, reach)) { Nav.setGoal(x, z, reach); Nav.drop(); }
        if (Nav.active()) return follow(c, p);
        if (Nav.finished() && Nav.sameGoal(x, z, reach) && Math.hypot(x - p.getX(), z - p.getZ()) <= reach + 0.6) {
            release(c); // the row of spots has been walked to the end; the caller is close enough now
            return true;
        }
        if (straight(c, p, x, z)) return true;
        Nav.plan(c, p, x, z, reach);
        if (!Nav.active()) {
            if (Math.hypot(x - p.getX(), z - p.getZ()) <= reach + 0.5) { release(c); return true; } // already standing close enough
            // no way found: remember it for a few seconds, so the search is not repeated every tick
            failedX = x; failedZ = z; failedReach = reach; failedAt = System.currentTimeMillis();
            return false;
        }
        return follow(c, p);
    }

    /** Can the player walk straight to a floor spot on the same level: solid floor all the way, nothing in the way? */
    private static boolean clearLine(MinecraftClient c, ClientPlayerEntity p, BlockPos wp) {
        double dx = wp.getX() + 0.5 - p.getX(), dz = wp.getZ() + 0.5 - p.getZ();
        double d = Math.hypot(dx, dz);
        int steps = Math.max(1, (int) Math.ceil(d / 0.25));
        for (int i = 1; i <= steps; i++) {
            double t = i / (double) steps;
            int bx = (int) Math.floor(p.getX() + dx * t), bz = (int) Math.floor(p.getZ() + dz * t);
            if (empty(c, new BlockPos(bx, wp.getY() - 1, bz))) return false; // gap, ledge or higher step on the way
        }
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps;
            int bx = (int) Math.floor(p.getX() + dx * t), bz = (int) Math.floor(p.getZ() + dz * t);
            if (!empty(c, new BlockPos(bx, wp.getY(), bz)) || !empty(c, new BlockPos(bx, wp.getY() + 1, bz))) return false; // wall
        }
        return true;
    }

    /** Walks the row of spots found by Nav, hopping up when the next spot is a block higher. */
    private static boolean follow(MinecraftClient c, ClientPlayerEntity p) {
        // Like a person, cut the corner: when the spot after the next one can be walked to in a straight line on the
        // same level, skip the one in between instead of turning at every block center.
        for (int skips = 0; skips < 3 && Nav.active(); skips++) {
            BlockPos cur = Nav.current();
            BlockPos nxt = Nav.ahead(1);
            if (cur == null || nxt == null || nxt.getY() != cur.getY()) break;
            if (Math.abs(p.getY() - cur.getY()) > 0.6) break; // hopping up: keep the careful way
            if (!clearLine(c, p, nxt)) break;
            Nav.next();
        }
        BlockPos wp = Nav.current();
        if (wp == null) { release(c); return true; } // the last spot was skipped to: the path is done
        if (Nav.stuck(p)) { stop(); return false; }
        double wx = wp.getX() + 0.5, wz = wp.getZ() + 0.5;
        double dx = wx - p.getX(), dz = wz - p.getZ();
        double d = Math.hypot(dx, dz);
        if (d < 0.42 && p.getY() >= wp.getY() - 0.2 && p.getY() <= wp.getY() + 1.0) {
            Nav.next();
            if (!Nav.active()) { c.options.forwardKey.setPressed(false); c.options.jumpKey.setPressed(false); }
            return true;
        }
        Look.at(p, new Vec3d(wx, p.getEyeY(), wz));
        float error = MathHelper.wrapDegrees((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0) - p.getYaw());
        boolean facing = Math.abs(error) < 35.0f;
        boolean go = facing && !someoneAhead(c, p, dx, dz);
        boolean up = wp.getY() > p.getY() + 0.45;
        c.options.forwardKey.setPressed(go);
        c.options.jumpKey.setPressed(up && go && d < 2.0); // start hopping early and keep holding until on top
        return true;
    }

    /** The old straight walk. False = ledge, wall or no progress; the keys are released. */
    private static boolean straight(MinecraftClient c, ClientPlayerEntity p, double x, double z) {
        if (Math.abs(x - lastX) > 0.05 || Math.abs(z - lastZ) > 0.05) { // new destination: stop near it, not on the exact dot
            lastX = x; lastZ = z;
            offX = (Math.random() - 0.5) * 0.16;
            offZ = (Math.random() - 0.5) * 0.16;
        }
        x += offX; z += offZ;
        double dx = x - p.getX(), dz = z - p.getZ();
        double d = Math.hypot(dx, dz);
        if (d < best - 0.05) { best = d; noProgress = 0; }
        else if (++noProgress > 40) { release(c); return false; }

        Look.at(p, new Vec3d(x, p.getEyeY(), z));
        float error = MathHelper.wrapDegrees((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0) - p.getYaw());
        boolean facing = Math.abs(error) < 10.0f;

        double nx = p.getX() + dx / Math.max(d, 0.01) * 0.6, nz = p.getZ() + dz / Math.max(d, 0.01) * 0.6;
        BlockPos under = BlockPos.ofFloored(nx, p.getY() - 0.5, nz);
        if (facing && empty(c, under) && empty(c, under.down())) { release(c); return false; }
        // something right in the way (a one-block step like a shulker box, or a wall): do not push against it,
        // hand over to the pathfinder at once so it can hop up or walk around instead of waiting for the timeout
        if (facing) {
            BlockPos feet = BlockPos.ofFloored(p.getX() + dx / Math.max(d, 0.01) * 0.45, p.getY() + 0.1, p.getZ() + dz / Math.max(d, 0.01) * 0.45);
            if (!empty(c, feet)) { release(c); return false; }
        }

        c.options.forwardKey.setPressed(facing && !someoneAhead(c, p, dx, dz));
        return true;
    }

    private static void release(MinecraftClient c) {
        c.options.forwardKey.setPressed(false);
        c.options.jumpKey.setPressed(false);
        yieldTicks = 0;
        best = Double.MAX_VALUE;
        noProgress = 0;
    }
}
