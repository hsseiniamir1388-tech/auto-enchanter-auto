package dev.gxlg.autoenchanter;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.concurrent.ThreadLocalRandom;

/** Turns the head toward a point a little each tick, like a hand moving the mouse, instead of snapping. */
public final class Look {
    private Look() {}

    private static BlockPos aimed = null;
    static int missed = 0;

    /** Aims at the top of the block (its middle if the top cannot be seen) and right-clicks it. True = clicked. */
    static boolean click(MinecraftClient c, ClientPlayerEntity p, BlockPos pos) {
        if (!pos.equals(aimed)) { aimed = pos.toImmutable(); missed = 0; }
        at(p, new Vec3d(pos.getX() + 0.5, pos.getY() + (missed < 30 ? 0.98 : 0.5), pos.getZ() + 0.5));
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

    /** Call every tick; returns true once the player is looking at the point and may click. */
    public static boolean at(ClientPlayerEntity p, Vec3d target) {
        Vec3d d = target.subtract(p.getEyePos());
        float ty = (float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90.0);
        float tp = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
        float dy = MathHelper.wrapDegrees(ty - p.getYaw());
        float dp = tp - p.getPitch();
        if (Math.abs(dy) < 2.0f && Math.abs(dp) < 2.0f) return true;
        float step = Tuning.TURN_DEG_PER_TICK * (0.7f + ThreadLocalRandom.current().nextFloat() * 0.6f);
        float ny = Math.abs(dy) <= step ? dy : Math.signum(dy) * step;
        float np = Math.abs(dp) <= step * 0.6f ? dp : Math.signum(dp) * step * 0.6f;
        p.setYaw(p.getYaw() + ny);
        p.setPitch(MathHelper.clamp(p.getPitch() + np, -90.0f, 90.0f));
        return false;
    }
}
