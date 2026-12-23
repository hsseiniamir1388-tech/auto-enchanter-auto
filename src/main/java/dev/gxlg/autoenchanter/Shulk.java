package dev.gxlg.autoenchanter;

import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.AnvilScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ShulkerBoxScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.DyeColor;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Shulker boxes within reach are found by their content, not their colour: every box that gets opened is
 * remembered (which usable armor kinds and which recipe books it holds), so later rounds skip boxes that
 * cannot help.
 * 1) finished (enchanted) armor and books left over from earlier pieces go back into the boxes
 * 2) the first box with a usable armor piece decides the kind; up to 9 pieces plus 9 of each needed book are taken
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
    private static final Map<BlockPos, Set<String>> known = new HashMap<>(); // armor kinds (usable pieces) seen per box
    private static final Map<BlockPos, Set<String>> seenBooks = new HashMap<>(); // recipe book specs seen per box
    private static final Map<BlockPos, Set<String>> heldKinds = new HashMap<>(); // every armor kind in a box (finished ones too)
    private static final Map<BlockPos, Integer> freeSlots = new HashMap<>(); // free slots seen in a box
    private static boolean memoryLoaded = false;
    private static final Map<BlockPos, Integer> attempts = new HashMap<>(); // walk failures per box in this run

    /** What earlier runs learned about the boxes (config/auto-enchanter-boxes.txt), so it goes straight to the right one. */
    private static void loadMemory() {
        if (memoryLoaded) return;
        memoryLoaded = true;
        try {
            java.nio.file.Path f = memFile();
            if (!java.nio.file.Files.exists(f)) return;
            for (String line : java.nio.file.Files.readAllLines(f)) {
                String[] w = line.split("\\|", -1);
                if (w.length < 5) continue;
                String[] p = w[0].trim().split("\\s+");
                if (p.length != 3) continue;
                BlockPos pos = new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
                freeSlots.put(pos, Integer.parseInt(w[1].trim()));
                known.put(pos, splitSet(w[2]));
                heldKinds.put(pos, splitSet(w[3]));
                seenBooks.put(pos, splitSet(w[4]));
            }
        } catch (Exception e) {
            AutoEnchanter.LOGGER.warn("Could not read the shulker notes, starting fresh: {}", e.toString());
        }
    }

    private static java.nio.file.Path memFile() {
        return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("auto-enchanter-boxes.txt");
    }

    private static Set<String> splitSet(String s) {
        Set<String> out = new HashSet<>();
        for (String part : s.trim().split(",")) if (!part.isEmpty()) out.add(part);
        return out;
    }

    private static String join(Set<String> s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String v : s) { if (sb.length() > 0) sb.append(','); sb.append(v); }
        return sb.toString();
    }

    /** Write down what is known about the boxes of this station (also used next session). */
    private static void saveMemory() {
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.player == null) return;
        try {
            java.nio.file.Path f = memFile();
            java.nio.file.Files.createDirectories(f.getParent());
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<BlockPos, Integer> e : freeSlots.entrySet()) {
                BlockPos pos = e.getKey();
                if (pos.getSquaredDistance(c.player.getBlockPos()) > 48 * 48) continue; // only this station
                sb.append(pos.getX()).append(' ').append(pos.getY()).append(' ').append(pos.getZ())
                  .append(" | ").append(e.getValue())
                  .append(" | ").append(join(known.get(pos)))
                  .append(" | ").append(join(heldKinds.get(pos)))
                  .append(" | ").append(join(seenBooks.get(pos))).append('\n');
            }
            java.nio.file.Files.writeString(f, sb.toString());
        } catch (Exception ignored) {
            // only a cache: the next run just looks into the boxes again
        }
    }

    static void newRun() {
        want = 0;
        loadMemory(); // remembered boxes are kept; boxes not looked into this run are re-checked when nothing matches
        attempts.clear();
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
        Walk.resetFailures();
        MinecraftClient c = MinecraftClient.getInstance();
        depositing = c.player != null && (finishedArmor(c.player) > 0 || leftovers(c.player) > 0);
    }

    private static boolean finished(ItemStack st) {
        return AutoSet.complete(st);
    }

    private static int finishedArmor(ClientPlayerEntity p) {
        int k = 0;
        for (int i = 0; i < 36; i++) if (finished(p.getInventory().getStack(i))) k++;
        return k;
    }

    /** Recipe books in the inventory that no running piece needs (they are only taken when starting a batch). */
    private static int leftovers(ClientPlayerEntity p) {
        int k = 0;
        for (int i = 0; i < 36; i++) if (AutoSet.bookSpec(p.getInventory().getStack(i)) != null) k++;
        return k;
    }

    private static int free(ClientPlayerEntity p) {
        int k = 0;
        for (int i = 0; i < 36; i++) if (p.getInventory().getStack(i).isEmpty()) k++;
        return k;
    }

    /** A piece of the kind being worked on that can still be enchanted (raw, or partly enchanted by a finished step). */
    private static boolean isPiece(ItemStack st) {
        return kind != null && kind.equals(AutoSet.kindOf(st)) && AutoSet.usablePiece(st);
    }

    private static boolean isBook(ItemStack st, String spec) {
        return spec.equals(AutoSet.bookSpec(st));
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
        cool = Tuning.cadence(Tuning.SHULK_CLICK_TICKS);
    }

    /** Is it worth opening this box now? Known boxes are skipped when they cannot help, so it goes straight to the right box. */
    private static boolean relevant(MinecraftClient c, ClientPlayerEntity p, BlockPos pos) {
        Set<String> kinds = known.get(pos); // null = never looked into
        Set<String> books = seenBooks.get(pos);
        Integer fr = freeSlots.get(pos);
        if (fr != null && fr <= 0) return false; // known full
        DyeColor col = colorOf(c, pos);
        boolean plain = col == null || !Config.STRICT_COLORS; // with strictColors off, boxes are judged only by content
        if (depositing) {
            boolean uncolored = col == null;
            boolean output = hasPlain(c); // an uncolored box is around: that is the box for finished armor
            if (output && !uncolored && pass == 0) return false; // go to the uncolored box first, even if it stands further away
            if (!output && !plain) return false;
            if (output && uncolored) return true; // the uncolored box: any room in it is used
            Set<String> held = heldKinds.get(pos);
            boolean knownBox = held != null || books != null;
            if (!knownBox) return true; // never looked into: might be the right one
            for (int i = 0; i < 36; i++) { // books that were left over go back to a box that holds that book
                ItemStack st = p.getInventory().getStack(i);
                String spec = AutoSet.bookSpec(st);
                if (spec != null && books != null && books.contains(spec)) return true;
            }
            for (int i = 0; i < 36; i++) { // without an uncolored box: the box that already holds that kind of armor
                ItemStack st = p.getInventory().getStack(i);
                if (finished(st) && held != null && held.contains(AutoSet.kindOf(st))) return true;
            }
            return pass > 0; // second round: any box that may have room
        }
        if (kind == null) return plain && (kinds == null || kinds.contains(AutoSet.KINDS[want]));
        if (plain && have(p, null) < n && (kinds == null || kinds.contains(kind))) return true;
        for (String s : AutoSet.recipe(kind)) {
            DyeColor want = Config.STRICT_COLORS ? AutoSet.bookColor(AutoSet.id(s)) : null;
            if (want != null && col != want) continue;
            if (have(p, s) < n && (books == null || books.contains(s))) return true;
        }
        return false;
    }

    /** Is there an uncolored shulker box around? That is where finished armor is put; known boxes are trusted, not re-checked. */
    private static boolean hasPlain(MinecraftClient c) {
        for (BlockPos b : all) if (colorOf(c, b) == null) return true;
        return false;
    }

    /** Nothing matched what is remembered: only boxes that were never looked into get a first look. */
    private static boolean recheckUnknown(MinecraftClient c) {
        boolean any = false;
        for (BlockPos pos : all) {
            if (known.containsKey(pos) || seenBooks.containsKey(pos)) continue; // notes exist: trust them, do not open it again
            DyeColor col = colorOf(c, pos);
            boolean plain = col == null || !Config.STRICT_COLORS;
            if (!plain) { known.put(pos, new HashSet<>()); continue; } // with strictColors a coloured box never matters
            any = true;
        }
        if (any) { queue = new ArrayDeque<>(all); pass = 0; }
        return any;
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
                    queue = new ArrayDeque<>(all);
                    phase = P.NEXT;
                }
            }
            case NEXT -> {
                if (c.currentScreen != null) { p.closeHandledScreen(); return Result.RUN; }
                if (depositing && finishedArmor(p) == 0 && leftovers(p) == 0) {
                    depositing = false;
                    queue = new ArrayDeque<>(all);
                    pass = 0;
                }
                if (!depositing && kind != null && satisfied(p)) { phase = P.OPEN_ANVIL; t = 0; return Result.RUN; }
                BlockPos pos = queue.poll();
                while (pos != null && !relevant(c, p, pos)) pos = queue.poll();
                if (pos == null) {
                    if (recheckUnknown(c)) return Result.RUN; // restocked box? look inside the ones not opened yet
                    if (depositing) {
                        // no box of the same armor kind has room: second round, any box with a free slot
                        if (pass++ == 0) { queue = new ArrayDeque<>(all); return Result.RUN; }
                        return fail(Config.STRICT_COLORS
                            ? "Shulker: no plain shulker box has room for the finished pieces"
                            : "Shulker: all boxes are full, no room for the finished pieces");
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
                    double dy = p.getEyeY() - (pos.getY() + 0.5); // stay aimed a little inside the reach, so the click cannot miss
                    double r2 = 3.1 * 3.1 - dy * dy;
                    if (r2 < 0.3) { all.remove(pos); return Result.RUN; } // too far above or below to ever use from here
                    double reach = Math.max(0.35, Math.sqrt(r2) - 0.45);
                    if (Walk.step(c, p, pos.getX() + 0.5, pos.getZ() + 0.5, reach)) { queue.addFirst(pos); return Result.RUN; }
                    // no way right now: try it again after the other boxes (a second time is often enough after a hop or a short wait)
                    int tries = attempts.merge(pos, 1, Integer::sum);
                    all.remove(pos);
                    if (tries < 2) all.add(pos); // the next queue is built from all, so it comes last
                    return Result.RUN;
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
                boolean plain = curColor == null || !Config.STRICT_COLORS;
                int boxFree = 0;
                Set<String> boxKinds = new HashSet<>(); // armor kinds in the box (any state)
                Set<String> usable = new HashSet<>(); // armor kinds with a piece that can still be enchanted
                Set<String> boxBooks = new HashSet<>(); // recipe book specs in the box
                for (int i = 0; i < 27; i++) {
                    ItemStack st = h.getSlot(i).getStack();
                    if (st.isEmpty()) { boxFree++; continue; }
                    String k = AutoSet.kindOf(st);
                    if (k != null) {
                        boxKinds.add(k);
                        if (AutoSet.usablePiece(st)) usable.add(k);
                    }
                    String spec = AutoSet.bookSpec(st);
                    if (spec != null) boxBooks.add(spec);
                }
                known.put(curBox, usable);
                seenBooks.put(curBox, boxBooks);
                heldKinds.put(curBox, boxKinds);
                freeSlots.put(curBox, boxFree);
                if (depositing) {
                    boolean outputBox = curColor == null; // the uncolored box is the finished-armor box
                    if (boxFree > 0 && (outputBox || plain || pass > 0)) {
                        // books left over from earlier pieces go back into a box that holds that book, or any box with room
                        for (int i = 27; i < h.slots.size(); i++) {
                            ItemStack st = h.getSlot(i).getStack();
                            String spec = AutoSet.bookSpec(st);
                            if (spec != null && (boxBooks.contains(spec) || pass > 0)) { click(c, p, h, i); return Result.RUN; }
                        }
                        // finished armor goes into the uncolored box; without one, into a box that already holds that kind
                        for (int i = 27; i < h.slots.size(); i++) {
                            ItemStack st = h.getSlot(i).getStack();
                            if (finished(st) && (outputBox || pass > 0 || boxKinds.contains(AutoSet.kindOf(st)))) { click(c, p, h, i); return Result.RUN; }
                        }
                    }
                } else {
                    if (kind == null) {
                        for (int i = 0; i < 27 && kind == null; i++) {
                            ItemStack st = h.getSlot(i).getStack();
                            if (AutoSet.KINDS[want].equals(AutoSet.kindOf(st)) && AutoSet.usablePiece(st)) kind = AutoSet.KINDS[want];
                        }
                        if (kind != null) {
                            // books come from the boxes nearest to this armor box first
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
                                DyeColor want = Config.STRICT_COLORS ? AutoSet.bookColor(AutoSet.id(s)) : null;
                                boolean colorOk = want == null || curColor == want;
                                take |= colorOk && isBook(st, s) && have(p, s) < n;
                            }
                            if (take && free(p) > 0) { click(c, p, h, i); return Result.RUN; }
                        }
                    }
                }
                saveMemory(); // this box is done: its final content and free slots are written down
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
