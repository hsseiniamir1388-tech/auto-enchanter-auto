package dev.gxlg.autoenchanter;

import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.AnvilScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ShulkerBoxScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.DyeColor;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Shulker boxes within reach are found by their content, not their colour.
 * 1) finished (enchanted) armor in the inventory goes into a box that holds armor
 * 2) the first box with plain armor decides the kind; up to 9 pieces plus 9 of each needed book are taken
 * 3) the anvil is opened again
 */
public final class Shulk {
    private Shulk() {}

    public enum Result { RUN, DONE, NONE, FAIL }

    private enum P { CLOSE, NEXT, WAIT_OPEN, WORK, WAIT_CLOSE, OPEN_ANVIL, WAIT_ANVIL }

    private static final int RANGE = 12; // blocks from the starting spot
    private static final double REACH_SQ = 3.5 * 3.5;
    private static P phase = P.CLOSE;
    private static int want = 0; // index in AutoSet.KINDS: the armor kind being worked on
    private static final java.util.Map<BlockPos, java.util.Set<String>> known = new java.util.HashMap<>(); // plain armor seen per box

    static void newRun() {
        want = 0;
        known.clear();
    }
    private static List<BlockPos> all = new ArrayList<>();
    private static ArrayDeque<BlockPos> queue = new ArrayDeque<>();
    private static String kind;
    private static int n, pass, t, cool, anvilTries;
    private static boolean depositing;
    private static DyeColor curColor;
    private static BlockPos curBox;
    private static String error = "";

    public static String error() { return error; }

    private static List<BlockPos> findBoxes(MinecraftClient c, ClientPlayerEntity p, BlockPos center) {
        List<BlockPos> found = new ArrayList<>();
        for (BlockPos pos : BlockPos.iterateOutwards(center, RANGE, 3, RANGE)) {
            if (c.world.getBlockState(pos).isIn(BlockTags.SHULKER_BOXES)) found.add(pos.toImmutable());
        }
        found.sort(Comparator.comparingDouble(b -> p.getEyePos().squaredDistanceTo(Vec3d.ofCenter(b))));
        return found;
    }

    private static DyeColor colorOf(MinecraftClient c, BlockPos pos) {
        return c.world.getBlockState(pos).getBlock() instanceof ShulkerBoxBlock sb ? sb.getColor() : null;
    }

    /** One line per shulker box within reach: its colour and position. */
    public static List<String> describe(MinecraftClient c) {
        List<String> out = new ArrayList<>();
        if (c.player == null || c.world == null) return out;
        for (BlockPos b : findBoxes(c, c.player, c.player.getBlockPos())) {
            DyeColor col = colorOf(c, b);
            out.add((col == null ? "plain" : col.name().toLowerCase()) + " shulker at " + b.toShortString());
        }
        return out;
    }

    public static boolean available(MinecraftClient c) {
        return c.player != null && c.world != null && !findBoxes(c, c.player, c.player.getBlockPos()).isEmpty();
    }

    public static void begin() {
        phase = P.CLOSE;
        kind = null;
        n = 0;
        pass = 0;
        t = 0;
        anvilTries = 0;
        MinecraftClient c = MinecraftClient.getInstance();
        depositing = c.player != null && finishedArmor(c.player) > 0;
    }

    private static boolean finished(ItemStack st) {
        return AutoSet.kindOf(st) != null && AutoSet.count(st, false) > 0;
    }

    private static int finishedArmor(ClientPlayerEntity p) {
        int k = 0;
        for (int i = 0; i < 36; i++) if (finished(p.getInventory().getStack(i))) k++;
        return k;
    }

    private static int free(ClientPlayerEntity p) {
        int k = 0;
        for (int i = 0; i < 36; i++) if (p.getInventory().getStack(i).isEmpty()) k++;
        return k;
    }

    private static boolean isPiece(ItemStack st) {
        return kind != null && kind.equals(AutoSet.kindOf(st)) && AutoSet.count(st, false) == 0;
    }

    private static boolean isBook(ItemStack st, String spec) {
        String id = spec.substring(0, spec.indexOf(':'));
        int lvl = Integer.parseInt(spec.substring(spec.indexOf(':') + 1));
        return st.isOf(Items.ENCHANTED_BOOK) && AutoSet.count(st, true) == 1 && AutoSet.level(st, true, id) == lvl;
    }

    private static int have(ClientPlayerEntity p, String spec) {
        int k = 0;
        for (int i = 0; i < 36; i++) {
            ItemStack st = p.getInventory().getStack(i);
            if (spec == null ? isPiece(st) : isBook(st, spec)) k++;
        }
        return k;
    }

    private static boolean satisfied(ClientPlayerEntity p) {
        if (have(p, null) < n) return false;
        for (String s : AutoSet.recipe(kind)) if (have(p, s) < n) return false;
        return true;
    }

    private static Result fail(String why) {
        error = why;
        return Result.FAIL;
    }

    private static void click(MinecraftClient c, ClientPlayerEntity p, ScreenHandler h, int slot) {
        c.interactionManager.clickSlot(h.syncId, slot, 0, SlotActionType.QUICK_MOVE, p);
        cool = Tuning.jit(Tuning.SHULK_CLICK_TICKS);
    }

    /** Is it worth opening this box now? Saves a lot of time when there are many boxes. */
    private static boolean relevant(MinecraftClient c, ClientPlayerEntity p, BlockPos pos) {
        DyeColor col = colorOf(c, pos);
        boolean plain = col == null || !AutoSet.STRICT_COLORS;
        if (depositing) return plain;
        if (kind == null) return plain && (!known.containsKey(pos) || known.get(pos).contains(AutoSet.KINDS[want]));
        if (plain && have(p, null) < n) return true;
        for (String s : AutoSet.recipe(kind)) {
            DyeColor want = AutoSet.bookColor(s.substring(0, s.indexOf(':')));
            if (have(p, s) < n && (!AutoSet.STRICT_COLORS || want == null || col == want)) return true;
        }
        return false;
    }

    public static Result tick(MinecraftClient c) {
        ClientPlayerEntity p = c.player;
        if (p == null || c.world == null || c.interactionManager == null) return fail("Shulker: no world");
        if (c.options.backKey.isPressed()) return fail("Stopped: you pressed the back key");
        switch (phase) {
            case CLOSE -> {
                if (c.currentScreen != null) p.closeHandledScreen();
                if (++t >= 8) {
                    all = findBoxes(c, p, Walk.home() != null ? BlockPos.ofFloored(Walk.home()) : p.getBlockPos());
                    if (all.isEmpty()) return fail("Shulker: no shulker box within reach");
                    all.sort(Comparator.comparingInt(b -> colorOf(c, b) == null ? 0 : 1)); // plain boxes first (stable)
                    queue = new ArrayDeque<>(all);
                    phase = P.NEXT;
                }
            }
            case NEXT -> {
                if (c.currentScreen != null) { p.closeHandledScreen(); return Result.RUN; }
                if (depositing && finishedArmor(p) == 0) {
                    depositing = false;
                    queue = new ArrayDeque<>(all);
                    pass = 0;
                }
                if (!depositing && kind != null && satisfied(p)) { phase = P.OPEN_ANVIL; t = 0; return Result.RUN; }
                BlockPos pos = queue.poll();
                while (pos != null && !relevant(c, p, pos)) pos = queue.poll();
                if (pos == null) {
                    if (depositing) {
                        // no box of the same armor kind has room: second round, any plain box with a free slot
                        if (pass++ == 0) { queue = new ArrayDeque<>(all); return Result.RUN; }
                        return fail("Shulker: all plain boxes are full, no room for the finished pieces");
                    }
                    if (kind == null) {
                        if (++want >= AutoSet.KINDS.length) return Result.NONE;
                        queue = new ArrayDeque<>(all); // this armor is finished, on to the next one
                        return Result.RUN;
                    }
                    if (++pass >= 2) {
                        int m = have(p, null); // take what exists: a smaller last batch
                        for (String s : AutoSet.recipe(kind)) m = Math.min(m, have(p, s));
                        if (m <= 0) return fail("Shulker: could not collect a set for " + kind);
                        n = m;
                        phase = P.OPEN_ANVIL;
                        t = 0;
                        return Result.RUN;
                    }
                    queue = new ArrayDeque<>(all);
                    return Result.RUN;
                }
                double dist = p.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos));
                if (dist > REACH_SQ) {
                    if (Walk.step(c, p, pos.getX() + 0.5, pos.getZ() + 0.5)) { queue.addFirst(pos); return Result.RUN; }
                    if (dist > 4.4 * 4.4) { all.remove(pos); return Result.RUN; } // cannot get there
                }
                Walk.stop();
                curColor = colorOf(c, pos);
                if (!Look.click(c, p, pos)) {
                    if (Look.missed <= 100) queue.addFirst(pos); // after that: covered box, skip it
                    return Result.RUN;
                }
                curBox = pos;
                phase = P.WAIT_OPEN;
                t = 0;
            }
            case WAIT_OPEN -> {
                if (p.currentScreenHandler instanceof ShulkerBoxScreenHandler && c.currentScreen != null) {
                    cool = Tuning.jit(Tuning.SHULK_OPEN_WAIT);
                    phase = P.WORK;
                } else if (++t > 60) {
                    phase = P.NEXT; // blocked box: skip it
                }
            }
            case WORK -> {
                if (c.currentScreen == null || !(p.currentScreenHandler instanceof ShulkerBoxScreenHandler)) {
                    phase = P.NEXT;
                    return Result.RUN;
                }
                if (--cool > 0) return Result.RUN;
                ScreenHandler h = p.currentScreenHandler;
                boolean plain = curColor == null || !AutoSet.STRICT_COLORS;
                int boxFree = 0;
                java.util.Set<String> boxKinds = new java.util.HashSet<>();
                for (int i = 0; i < 27; i++) {
                    ItemStack st = h.getSlot(i).getStack();
                    if (st.isEmpty()) boxFree++;
                    else if (AutoSet.kindOf(st) != null) boxKinds.add(AutoSet.kindOf(st));
                }
                java.util.Set<String> raw = new java.util.HashSet<>();
                for (int i = 0; i < 27; i++) {
                    ItemStack st = h.getSlot(i).getStack();
                    if (AutoSet.kindOf(st) != null && AutoSet.count(st, false) == 0) raw.add(AutoSet.kindOf(st));
                }
                known.put(curBox, raw);
                if (depositing) {
                    if (plain && boxFree > 0) {
                        // finished pieces only go into the box that already holds that kind of armor
                        for (int i = 27; i < h.slots.size(); i++) {
                            ItemStack st = h.getSlot(i).getStack();
                            if (finished(st) && (pass > 0 || boxKinds.contains(AutoSet.kindOf(st)))) { click(c, p, h, i); return Result.RUN; }
                        }
                    }
                } else {
                    if (kind == null) {
                        for (int i = 0; i < 27 && kind == null && plain; i++) {
                            ItemStack st = h.getSlot(i).getStack();
                            String k = AutoSet.kindOf(st);
                            if (AutoSet.KINDS[want].equals(k) && AutoSet.count(st, false) == 0) kind = k;
                        }
                        if (kind != null) {
                            // books come from the boxes in this armor box's own row first: nearest to it
                            BlockPos armorBox = curBox;
                            all.sort(Comparator.comparingDouble(b -> b.getSquaredDistance(armorBox)));
                            queue = new ArrayDeque<>(all);
                            queue.remove(armorBox);
                            n = Math.min(9, free(p) / 4);
                            if (n == 0) return fail("Shulker: the inventory is too full");
                        }
                    }
                    if (kind != null) {
                        for (int i = 0; i < 27; i++) {
                            ItemStack st = h.getSlot(i).getStack();
                            if (st.isEmpty()) continue;
                            boolean take = plain && isPiece(st) && have(p, null) < n;
                            for (String s : AutoSet.recipe(kind)) {
                                DyeColor want = AutoSet.bookColor(s.substring(0, s.indexOf(':')));
                                boolean colorOk = !AutoSet.STRICT_COLORS || want == null || curColor == want;
                                take |= colorOk && isBook(st, s) && have(p, s) < n;
                            }
                            if (take && free(p) > 0) { click(c, p, h, i); return Result.RUN; }
                        }
                    }
                }
                p.closeHandledScreen();
                phase = P.WAIT_CLOSE;
            }
            case WAIT_CLOSE -> {
                if (c.currentScreen == null) phase = P.NEXT;
            }
            case OPEN_ANVIL -> {
                if (c.currentScreen != null) { p.closeHandledScreen(); return Result.RUN; }
                Vec3d home = Walk.home();
                if (home != null && Math.hypot(home.x - p.getX(), home.z - p.getZ()) > 0.35) {
                    if (!Walk.step(c, p, home.x, home.z)) return fail("Walk: cannot get back to the anvil spot");
                    return Result.RUN;
                }
                Walk.stop();
                BlockPos a = null;
                double bd = 4.5 * 4.5;
                for (BlockPos pos : BlockPos.iterateOutwards(p.getBlockPos(), 5, 4, 5)) {
                    if (!c.world.getBlockState(pos).isIn(BlockTags.ANVIL)) continue;
                    double d = p.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos));
                    if (d <= bd) { bd = d; a = pos.toImmutable(); }
                }
                if (a == null) return fail("Shulker: no anvil within reach");
                if (!Look.click(c, p, a)) return Look.missed > 100 ? fail("Shulker: cannot aim at the anvil") : Result.RUN;
                Worker.noteAnvil(a);
                phase = P.WAIT_ANVIL;
                t = 0;
            }
            case WAIT_ANVIL -> {
                if (c.currentScreen instanceof AnvilScreen) return Result.DONE;
                if (++t > 60) {
                    if (++anvilTries > 3) return fail("Shulker: the anvil did not open");
                    phase = P.OPEN_ANVIL;
                }
            }
        }
        return Result.RUN;
    }
}
