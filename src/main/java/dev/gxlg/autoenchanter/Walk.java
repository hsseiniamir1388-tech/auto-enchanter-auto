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

    static void setHome(ClientPlayerEntity p) {
        home = new Vec3d(p.getX(), p.getY(), p.getZ());
    }

    static Vec3d home() { return home; }

    static void stop() {
        MinecraftClient.getInstance().options.forwardKey.setPressed(false);
        best = Double.MAX_VALUE;
        noProgress = 0;
    }

    private static boolean empty(MinecraftClient c, BlockPos pos) {
        return c.world.getBlockState(pos).getCollisionShape(c.world, pos).isEmpty();
    }

    /** One tick of walking toward (x, z). False = cannot go on (ledge or blocked); the keys are released. */
    static boolean step(MinecraftClient c, ClientPlayerEntity p, double x, double z) {
        double dx = x - p.getX(), dz = z - p.getZ();
        double d = Math.hypot(dx, dz);
        if (d < best - 0.05) { best = d; noProgress = 0; }
        else if (++noProgress > 40) { stop(); return false; }

        Look.at(p, new Vec3d(x, p.getEyeY(), z));
        float error = MathHelper.wrapDegrees((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0) - p.getYaw());
        boolean facing = Math.abs(error) < 10.0f;

        double nx = p.getX() + dx / Math.max(d, 0.01) * 0.6, nz = p.getZ() + dz / Math.max(d, 0.01) * 0.6;
        BlockPos under = BlockPos.ofFloored(nx, p.getY() - 0.5, nz);
        if (facing && empty(c, under) && empty(c, under.down())) { stop(); return false; }

        c.options.forwardKey.setPressed(facing);
        return true;
    }
}
