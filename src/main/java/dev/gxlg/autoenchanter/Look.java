package dev.gxlg.autoenchanter;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;

import java.util.concurrent.ThreadLocalRandom;

/** Moves the view toward a point over several ticks, like a hand on the mouse, and right-clicks once the crosshair is on the block. */
public final class Look {
    private Look() {}

    private static BlockPos aimed = null;
    private static Vec3d spot = null;
    static int missed = 0;

    private static final Axis yawAxis = new Axis();
    private static final Axis pitchAxis = new Axis();
    private static float gainYaw = 1.3f, dampYaw = 0.72f, gainPitch = 1.05f, dampPitch = 0.76f;
    private static float capYaw = 24f, capPitch = 15f;
    private static Vec3d focus = null;
    private static long touched = 0L;

    /** Aims at a spot on the block (its middle if that cannot be seen) and right-clicks it. True = clicked. */
    static boolean click(MinecraftClient c, ClientPlayerEntity p, BlockPos pos) {
        if (!pos.equals(aimed)) { aimed = pos.toImmutable(); missed = 0; spot = pick(c, p, pos); }
        at(p, missed < 25 ? spot : bounds(c, pos).getCenter());
        if (!(p.raycast(4.5, 1.0f, false) instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
            || !hit.getBlockPos().equals(pos)) {
            missed++;
            return false;
        }
        c.interactionManager.interactBlock(p, Hand.MAIN_HAND, hit);
        p.swingHand(Hand.MAIN_HAND);
        AutoEnchanter.LOGGER.info("Click {} side {} at {}", c.world.getBlockState(pos).getBlock(), hit.getSide(), pos.toShortString());
        aimed = null;
        return true;
    }

    private static Box bounds(MinecraftClient c, BlockPos pos) {
        VoxelShape s = c.world.getBlockState(pos).getOutlineShape(c.world, pos);
        return (s.isEmpty() ? new Box(0, 0, 0, 1, 1, 1) : s.getBoundingBox()).offset(pos.getX(), pos.getY(), pos.getZ());
    }

    /** Somewhere on the part of the block that faces the player, not always the same pixel. */
    private static Vec3d pick(MinecraftClient c, ClientPlayerEntity p, BlockPos pos) {
        Box b = bounds(c, pos);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Vec3d eye = p.getEyePos();
        Vec3d mid = b.getCenter();
        double x = MathHelper.lerp(0.2 + r.nextDouble() * 0.6, b.minX, b.maxX);
        double z = MathHelper.lerp(0.2 + r.nextDouble() * 0.6, b.minZ, b.maxZ);
        double top = b.maxY - 0.01;
        if (eye.y < top - 0.4 && r.nextDouble() < 0.6) { // standing lower: use the side instead of stretching up
            double y = MathHelper.lerp(0.25 + r.nextDouble() * 0.55, b.minY, b.maxY);
            if (Math.abs(eye.x - mid.x) > Math.abs(eye.z - mid.z)) x = eye.x > mid.x ? b.maxX - 0.01 : b.minX + 0.01;
            else z = eye.z > mid.z ? b.maxZ - 0.01 : b.minZ + 0.01;
            return new Vec3d(x, y, z);
        }
        return new Vec3d(x, top, z);
    }

    /** Call every tick; returns true once the player is looking at the point and may click. */
    public static boolean at(ClientPlayerEntity p, Vec3d target) {
        long now = System.currentTimeMillis();
        if (now - touched > 150L) { yawAxis.vel = 0; pitchAxis.vel = 0; } // nobody moved the mouse for a while
        touched = now;
        if (focus == null || focus.squaredDistanceTo(target) > 4.0E-4) tune(target);

        Vec3d d = target.subtract(p.getEyePos());
        float ty = (float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90.0);
        float tp = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
        float dy = MathHelper.wrapDegrees(ty - p.getYaw());
        float dp = tp - p.getPitch();
        if (Math.abs(dy) < 1.8f && Math.abs(dp) < 1.8f && Math.hypot(yawAxis.vel, pitchAxis.vel) < 6.0) return true;

        yawAxis.step(dy, gainYaw, dampYaw, capYaw);
        pitchAxis.step(dp, gainPitch, dampPitch, capPitch);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        float jy = (r.nextFloat() - 0.5f) * 0.14f;
        float jp = (r.nextFloat() - 0.5f) * 0.10f;
        p.setYaw(p.getYaw() + (float) yawAxis.delta + jy);
        p.setPitch(MathHelper.clamp(p.getPitch() + (float) pitchAxis.delta + jp, -89.5f, 89.5f));
        return false;
    }

    /** A new point to look at: every turn gets a slightly different speed so no two flicks are identical. */
    private static void tune(Vec3d target) {
        focus = target;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        gainYaw = 1.22f + r.nextFloat() * 0.2f;
        dampYaw = 0.66f + r.nextFloat() * 0.12f;
        capYaw = 21f + r.nextFloat() * 6f;
        gainPitch = 0.95f + r.nextFloat() * 0.2f;
        dampPitch = 0.70f + r.nextFloat() * 0.12f;
        capPitch = 13f + r.nextFloat() * 5f;
    }

    /** One turning direction: it picks up speed, swings a little past the point and settles back. */
    private static final class Axis {
        double vel, delta; // degrees per tick, degrees moved this tick

        /** Closed-form step of a damped turn, so it stays stable for any gap. */
        void step(double gap, float gain, float damp, float cap) {
            double wd = gain * Math.sqrt(Math.max(1.0E-6, 1.0 - (double) damp * damp));
            double decay = Math.exp(-damp * gain);
            double a = gap;
            double b = (vel + damp * gain * gap) / wd;
            double p = a * Math.cos(wd) + b * Math.sin(wd);
            double move = gap - decay * p;
            double v = decay * (-damp * gain * p + wd * (-a * Math.sin(wd) + b * Math.cos(wd)));
            if (Math.abs(move) > cap) { move = Math.signum(move) * cap; v = move; }
            delta = move;
            vel = v;
        }
    }
}
