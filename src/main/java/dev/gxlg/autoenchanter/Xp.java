package dev.gxlg.autoenchanter;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.AnvilScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/**
 * Gets XP from the lever: closes the anvil, turns the lever on, adds up the XP of the orbs around the player,
 * turns the lever off once there is enough on the ground, waits until it is all picked up, opens the anvil again.
 */
public final class Xp {
    private Xp() {}

    private static BlockPos savedLever = null;
    private static boolean weOn = false; // we turned the lever on and have not turned it off yet

    private static java.nio.file.Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("auto-enchanter-lever.txt");
    }

    public static void setLever(BlockPos pos) {
        savedLever = pos;
        try {
            if (pos == null) java.nio.file.Files.deleteIfExists(file());
            else java.nio.file.Files.writeString(file(), pos.getX() + " " + pos.getY() + " " + pos.getZ());
        } catch (java.io.IOException ignored) {
            // it just will not be remembered after a restart
        }
    }

    public static BlockPos getLever() { return savedLever; }

    public static void load() {
        try {
            String[] w = java.nio.file.Files.readString(file()).trim().split("\\s+");
            savedLever = new BlockPos(Integer.parseInt(w[0]), Integer.parseInt(w[1]), Integer.parseInt(w[2]));
        } catch (Exception ignored) {
            savedLever = null;
        }
    }

    public enum Result { RUN, DONE, FAIL }

    private enum P { CLOSE, LEVER_ON, COLLECT, LEVER_OFF, ABSORB, OPEN_ANVIL, WAIT_ANVIL }

    private static P phase = P.CLOSE;
    private static int target, t, anvilTries;
    private static String error = "";

    public static String error() { return error; }

    /** Only open an anvil again (the one in use is gone), no XP. */
    public static void beginReopen() {
        target = 0;
        phase = P.CLOSE;
        t = 0;
        anvilTries = 0;
        reopenOnly = true;
    }

    private static boolean reopenOnly = false;

    /** Safety: if the lever is still on because of us (cancel, error, disconnect), turn it off so XP is not wasted. */
    public static void emergencyOff() {
        MinecraftClient c = MinecraftClient.getInstance();
        ClientPlayerEntity p = c.player;
        if (weOn && p != null && c.world != null && c.interactionManager != null) {
            BlockPos lever = find(c, p, true);
            if (lever != null && leverOn(c, lever)) {
                c.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(leverPoint(c, lever), Direction.UP, lever, false));
                p.swingHand(Hand.MAIN_HAND);
            }
        }
        weOn = false;
    }

    public static void begin(int levels) {
        reopenOnly = false;
        target = levels;
        phase = P.CLOSE;
        t = 0;
        anvilTries = 0;
        missed = 0;
    }

    private static int points(int level) {
        if (level <= 16) return level * level + 6 * level;
        if (level <= 31) return (int) (2.5 * level * level - 40.5 * level + 360);
        return (int) (4.5 * level * level - 162.5 * level + 2220);
    }

    private static int nextLevelPoints(int level) {
        if (level <= 15) return 2 * level + 7;
        if (level <= 30) return 5 * level - 38;
        return 9 * level - 158;
    }

    private static int have(ClientPlayerEntity p) {
        return points(p.experienceLevel) + Math.round(p.experienceProgress * nextLevelPoints(p.experienceLevel));
    }

    private static int orbs(MinecraftClient c, ClientPlayerEntity p, boolean countOnly) {
        var list = c.world.getEntitiesByClass(ExperienceOrbEntity.class, p.getBoundingBox().expand(Tuning.XP_ORB_RADIUS), e -> true);
        if (countOnly) return list.size();
        int sum = 0;
        for (ExperienceOrbEntity o : list) sum += o.getValue();
        return sum;
    }

    private static BlockPos find(MinecraftClient c, ClientPlayerEntity p, boolean lever) {
        if (lever && savedLever != null) {
            boolean ok = c.world.getBlockState(savedLever).isOf(Blocks.LEVER)
                && p.getEyePos().squaredDistanceTo(Vec3d.ofCenter(savedLever)) <= 4.5 * 4.5;
            return ok ? savedLever : null;
        }
        BlockPos best = null;
        double bd = 4.5 * 4.5;
        for (BlockPos pos : BlockPos.iterateOutwards(p.getBlockPos(), 5, 4, 5)) {
            var st = c.world.getBlockState(pos);
            if (lever ? !st.isOf(Blocks.LEVER) : !st.isIn(BlockTags.ANVIL)) continue;
            double d = p.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos));
            if (d <= bd) { bd = d; best = pos.toImmutable(); }
        }
        return best;
    }

    /** Turns toward the block; clicks it only once the head is on it. True = clicked. */
    private static boolean use(MinecraftClient c, ClientPlayerEntity p, BlockPos pos) {
        if (!Look.at(p, Vec3d.ofCenter(pos))) return false;
        c.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false));
        p.swingHand(Hand.MAIN_HAND);
        return true;
    }

    /** Middle of the lever's own hitbox. The middle of the block is usually empty air next to the lever. */
    private static Vec3d leverPoint(MinecraftClient c, BlockPos lever) {
        var shape = c.world.getBlockState(lever).getOutlineShape(c.world, lever);
        return shape.isEmpty() ? Vec3d.ofCenter(lever) : shape.getBoundingBox().offset(lever).getCenter();
    }

    private static int missed = 0;

    /** Turns to the lever and clicks it once the crosshair is on it, with the real hit point and side. */
    private static boolean clickLever(MinecraftClient c, ClientPlayerEntity p, BlockPos lever) {
        Look.at(p, leverPoint(c, lever));
        if (!(p.raycast(4.5, 1.0f, false) instanceof BlockHitResult hit) || hit.getType() != net.minecraft.util.hit.HitResult.Type.BLOCK || !hit.getBlockPos().equals(lever)) {
            missed++;
            return false;
        }
        missed = 0;
        c.interactionManager.interactBlock(p, Hand.MAIN_HAND, hit);
        p.swingHand(Hand.MAIN_HAND);
        AutoEnchanter.LOGGER.info("Lever click at {} (was {})", lever.toShortString(), leverOn(c, lever) ? "on" : "off");
        return true;
    }

    private static boolean leverOn(MinecraftClient c, BlockPos lever) {
        return c.world.getBlockState(lever).get(Properties.POWERED);
    }

    private static Result fail(String why) {
        error = why;
        return Result.FAIL;
    }

    public static Result tick(MinecraftClient c) {
        ClientPlayerEntity p = c.player;
        if (p == null || c.world == null || c.interactionManager == null) return fail("XP: no world");
        BlockPos lever;
        switch (phase) {
            case CLOSE -> {
                if (c.currentScreen != null) p.closeHandledScreen();
                if (++t >= Tuning.jit(Tuning.XP_CLOSE_TICKS)) { phase = reopenOnly ? P.OPEN_ANVIL : P.LEVER_ON; t = 0; }
            }
            case LEVER_ON -> {
                lever = find(c, p, true);
                if (lever == null) return fail(savedLever != null ? "XP: the saved lever is missing or too far from you (stand within 4 blocks)" : "XP: no lever within reach; look at it and use /autoenchanter setlever");
                if (!leverOn(c, lever)) {
                    if (!clickLever(c, p, lever)) return missed > 60 ? fail("XP: cannot aim at the lever (something in the way?)") : Result.RUN;
                    weOn = true;
                }
                phase = P.COLLECT;
                t = 0;
            }
            case COLLECT -> {
                lever = find(c, p, true);
                if (lever == null) return fail("XP: lost the lever");
                Look.at(p, leverPoint(c, lever)); // stay aimed, so turning it off takes no time
                if (++t < Tuning.XP_SETTLE_TICKS) return Result.RUN;
                if (have(p) + orbs(c, p, false) >= points(target) + 2) {
                    phase = P.LEVER_OFF;
                    t = Tuning.LEVER_RETRY_TICKS; // click right away
                    return tick(c);
                }
                if (t > 1200) return fail("XP: not enough XP arrived in 60 seconds");
                // the "on" click never reached the server: click again
                if (!leverOn(c, lever) && t % Tuning.LEVER_RETRY_TICKS == 0) clickLever(c, p, lever);
            }
            case LEVER_OFF -> {
                lever = find(c, p, true);
                if (lever == null) return fail("XP: lost the lever, check that the farm is off");
                if (!leverOn(c, lever)) { // the server confirmed it
                    weOn = false;
                    phase = P.ABSORB;
                    t = 0;
                } else if (++t >= Tuning.LEVER_RETRY_TICKS) {
                    if (clickLever(c, p, lever)) t = 0;
                    else if (missed > 60) return fail("XP: cannot aim at the lever, turn the farm off by hand");
                }
            }
            case ABSORB -> {
                t++;
                boolean none = orbs(c, p, true) == 0;
                if (none && p.experienceLevel >= target) { phase = P.OPEN_ANVIL; t = 0; }
                else if (none && t > 20 || t > 200) {
                    if (p.experienceLevel >= target) { phase = P.OPEN_ANVIL; t = 0; }
                    else { phase = P.LEVER_ON; t = 0; } // still short: run the lever again
                }
            }
            case OPEN_ANVIL -> {
                BlockPos a = find(c, p, false);
                if (a == null) return fail("XP: no anvil within reach");
                if (!use(c, p, a)) return Result.RUN;
                Worker.noteAnvil(a);
                phase = P.WAIT_ANVIL;
                t = 0;
            }
            case WAIT_ANVIL -> {
                if (c.currentScreen instanceof AnvilScreen) return Result.DONE;
                if (++t > 60) {
                    if (++anvilTries > 3) return fail("XP: the anvil did not open");
                    phase = P.OPEN_ANVIL;
                }
            }
        }
        return Result.RUN;
    }
}
