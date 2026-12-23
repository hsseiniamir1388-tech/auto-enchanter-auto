package dev.gxlg.autoenchanter;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.AnvilScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.screen.slot.SlotActionType;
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
    private static BlockPos activeLever = null; // the lever we actually switched on in this run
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

    private enum P { CLOSE, BOTTLES, LEVER_ON, COLLECT, LEVER_OFF, ABSORB, OPEN_ANVIL, WAIT_ANVIL }

    private static int restoreSlot = -1; // hotbar slot the player had in hand before the bottles were used

    /** Hotbar index (0-8) holding a Bottle o' Enchanting, or -1. */
    private static int bottleHotbar(ClientPlayerEntity p) {
        for (int i = 0; i < 9; i++) if (p.getInventory().getStack(i).isOf(Items.EXPERIENCE_BOTTLE)) return i;
        return -1;
    }

    /** Inventory index (9-35) of a Bottle o' Enchanting outside the hotbar, or -1. */
    private static int bottleBag(ClientPlayerEntity p) {
        for (int i = 9; i < 36; i++) if (p.getInventory().getStack(i).isOf(Items.EXPERIENCE_BOTTLE)) return i;
        return -1;
    }

    private static boolean hasBottles(ClientPlayerEntity p) {
        return bottleHotbar(p) >= 0 || bottleBag(p) >= 0;
    }

    private static int emptyHotbar(ClientPlayerEntity p) {
        for (int i = 0; i < 9; i++) if (p.getInventory().getStack(i).isEmpty()) return i;
        return 0;
    }

    private static void leaveBottles(ClientPlayerEntity p) {
        if (restoreSlot >= 0) p.getInventory().setSelectedSlot(restoreSlot);
        restoreSlot = -1;
    }

    private static P phase = P.CLOSE;
    private static int target, t, anvilTries, offTries;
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

    private static BlockPos wantOff = null; // a lever of ours that may still be running after a stop
    private static int offWait = 0, offClicks = 0;

    /** Safety: if the lever is still on because of us (cancel, error, disconnect), turn it off so XP is not wasted. */
    public static void emergencyOff() {
        MinecraftClient c = MinecraftClient.getInstance();
        ClientPlayerEntity p = c.player;
        if (weOn && p != null && c.world != null && c.interactionManager != null) {
            // only a lever we know for sure is ours, never a random one that happens to be nearby
            BlockPos lever = activeLever != null ? activeLever : savedLever;
            boolean near = lever != null && c.world.getBlockState(lever).isOf(Blocks.LEVER)
                && p.getEyePos().squaredDistanceTo(Vec3d.ofCenter(lever)) <= 4.5 * 4.5;
            if (near && leverOn(c, lever)) {
                c.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(leverPoint(c, lever), Direction.UP, lever, false));
                p.swingHand(Hand.MAIN_HAND);
                wantOff = lever; // one click is not proof: guard() keeps checking until the lever really is off
                offWait = 0;
                offClicks = 1;
            }
        }
        weOn = false;
        activeLever = null;
    }

    /** Called every tick: if a stop or an error left a lever of ours still running, click it until the server shows it off. */
    public static void guard() {
        if (wantOff == null) return;
        MinecraftClient c = MinecraftClient.getInstance();
        ClientPlayerEntity p = c.player;
        if (p == null || c.world == null || c.interactionManager == null || !c.world.getBlockState(wantOff).isOf(Blocks.LEVER)) { wantOff = null; return; }
        if (!leverOn(c, wantOff)) { wantOff = null; offWait = 0; offClicks = 0; return; } // confirmed off
        if (p.getEyePos().squaredDistanceTo(Vec3d.ofCenter(wantOff)) > 4.5 * 4.5 || offClicks >= 20) { wantOff = null; return; } // out of reach: nothing more we can do
        if (++offWait < 10) return; // give the server time to show the last click
        offWait = 0;
        c.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(leverPoint(c, wantOff), Direction.UP, wantOff, false));
        p.swingHand(Hand.MAIN_HAND);
        offClicks++;
    }

    /** Try the same XP trip again after a failure (lag, lever not noticed): keeps the target. */
    public static void resume() {
        phase = P.CLOSE;
        t = 0;
        anvilTries = 0;
        offTries = 0;
        missed = 0;
    }

    public static void begin(int levels) {
        reopenOnly = false;
        target = levels;
        phase = P.CLOSE;
        t = 0;
        anvilTries = 0;
        offTries = 0;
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
        if (lever && savedLever != null) { // saved lever first; if it is out of reach, fall back to the nearest one
            boolean ok = c.world.getBlockState(savedLever).isOf(Blocks.LEVER)
                && p.getEyePos().squaredDistanceTo(Vec3d.ofCenter(savedLever)) <= 4.5 * 4.5;
            if (ok) return savedLever;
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
                if (++t >= Tuning.jit(Tuning.XP_CLOSE_TICKS)) {
                    phase = reopenOnly ? P.OPEN_ANVIL : hasBottles(p) ? P.BOTTLES : P.LEVER_ON;
                    t = 0;
                }
            }
            case BOTTLES -> {
                // Bottles o' Enchanting in the inventory: throw them right here, no walking to the lever needed
                if (c.currentScreen != null || p.currentScreenHandler != p.playerScreenHandler) { t = 0; return Result.RUN; } // wait until the anvil is fully closed
                if (restoreSlot < 0) restoreSlot = p.getInventory().getSelectedSlot();
                if (have(p) + orbs(c, p, false) >= points(target) + 2) { leaveBottles(p); phase = P.ABSORB; t = 0; return Result.RUN; }
                int hot = bottleHotbar(p);
                if (hot < 0) {
                    int bag = bottleBag(p);
                    if (bag < 0) { // nothing left: the lever has to do the rest
                        leaveBottles(p);
                        if (find(c, p, true) == null) return fail("XP: ran out of Bottles o' Enchanting and there is no lever within reach");
                        phase = P.LEVER_ON;
                        t = 0;
                        return Result.RUN;
                    }
                    if (t > 0) { t--; return Result.RUN; }
                    c.interactionManager.clickSlot(p.currentScreenHandler.syncId, bag, emptyHotbar(p), SlotActionType.SWAP, p); // pull a stack into the hotbar
                    t = 3;
                    return Result.RUN;
                }
                if (t > 0) { t--; return Result.RUN; }
                if (p.getInventory().getSelectedSlot() != hot) { p.getInventory().setSelectedSlot(hot); t = 1; return Result.RUN; }
                c.interactionManager.interactItem(p, Hand.MAIN_HAND);
                p.swingHand(Hand.MAIN_HAND);
                t = Tuning.cadence(Tuning.BOTTLE_THROW_TICKS);
                return Result.RUN;
            }
            case LEVER_ON -> {
                lever = find(c, p, true);
                if (lever == null) return fail(savedLever != null ? "XP: the saved lever is missing or too far from you (stand within 4 blocks)" : "XP: no lever within reach; look at it and use /autoenchanter setlever");
                if (!leverOn(c, lever)) {
                    if (!clickLever(c, p, lever)) return missed > 60 ? fail("XP: cannot aim at the lever (something in the way?)") : Result.RUN;
                    weOn = true;
                    activeLever = lever;
                    wantOff = null; // it is running on purpose now
                    offWait = 0;
                    offClicks = 0;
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
                    offTries = 0;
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
                    activeLever = null;
                    wantOff = null;
                    phase = P.ABSORB;
                    t = 0;
                } else if (++t >= Tuning.LEVER_RETRY_TICKS) {
                    if (clickLever(c, p, lever)) {
                        t = 0;
                        if (++offTries > 6) return fail("XP: the lever does not stay off, check the farm by hand");
                    } else if (missed > 60) return fail("XP: cannot aim at the lever, turn the farm off by hand");
                }
            }
            case ABSORB -> {
                t++;
                boolean none = orbs(c, p, true) == 0;
                if (none && p.experienceLevel >= target) { phase = P.OPEN_ANVIL; t = 0; }
                else if (none && t > 20 || t > 200) {
                    if (p.experienceLevel >= target) { phase = P.OPEN_ANVIL; t = 0; }
                    else { phase = hasBottles(p) ? P.BOTTLES : P.LEVER_ON; t = 0; } // still short: bottles first, then the lever
                }
            }
            case OPEN_ANVIL -> {
                BlockPos a = find(c, p, false);
                if (a == null) return fail("XP: no anvil within reach");
                if (!Look.click(c, p, a)) return Look.missed > 100 ? fail("XP: cannot aim at the anvil") : Result.RUN;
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
