package dev.gxlg.autoenchanter;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.concurrent.ThreadLocalRandom;

/** Turns the head toward a point a little each tick, like a hand moving the mouse, instead of snapping. */
public final class Look {
    private Look() {}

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
