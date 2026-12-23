package dev.gxlg.autoenchanter;

import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.AnvilScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextWidget;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;

import java.util.*;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static dev.gxlg.autoenchanter.DataStructures.*;

public class Worker {

    private static TextWidget textDisplay;
    private static ButtonWidget buttonSelect, buttonCalculate, buttonCancel, buttonStart, buttonAuto;
    private static boolean auto = false;
    private static int autoDelay = 0;
    private static boolean fetched = false;
    private static BlockPos anvilPos = null;
    private static int noScreen = 0;
    private static State afterXp = State.EXEC;

    static void noteAnvil(BlockPos pos) { anvilPos = pos; }
    private static int donePieces = 0;
    private static final long[] bucketMs = new long[State.values().length];
    private static long startMs = 0;
    private static State state = State.UNSET;


    private static final List<Integer> selected = new ArrayList<>();

    private static int enchantCost = 0;
    private static boolean readyToEnchant = false;
    private static Utils.ShapePool search = null;
    private static IterItem<Shape> current = null;
    private static List<AnvilItem> operations = null;

    public static void setup(TextWidget text, ButtonWidget select, ButtonWidget calculate, ButtonWidget start, ButtonWidget cancel, ButtonWidget autoBtn) {
        buttonAuto = autoBtn;
        textDisplay = text;
        buttonSelect = select;
        buttonCalculate = calculate;
        buttonStart = start;
        buttonCancel = cancel;

        if (state == State.XP || state == State.EXEC || state == State.SHULK) {
            showText(state == State.XP ? "Getting XP..." : state == State.SHULK ? "Fetching items from shulkers..." : "Enchanting, please don't use the mouse...", Colors.GREEN);
            buttonSelect.visible = false;
            buttonAuto.visible = false;
            buttonCalculate.visible = false;
            buttonCancel.visible = true;
            buttonStart.visible = false;
        } else if (state == State.CALCULATE) {
            showText("Calculating...", Colors.BLUE);
            buttonSelect.visible = false;
            buttonAuto.visible = false;
            buttonCalculate.visible = false;
            buttonCancel.visible = true;
            buttonStart.visible = false;

        } else if (readyToEnchant) {
            ready();
        } else {
            cancel();
        }
    }

    public static void ready() {
        showText("Can enchant for " + enchantCost + " lvls", Colors.GREEN);
        buttonSelect.visible = false;
        buttonAuto.visible = false;
        buttonCalculate.visible = false;
        buttonCancel.visible = true;
        buttonStart.visible = true;
        state = State.UNSET;
    }

    public static void select() {
        showText("Select items to use", Colors.YELLOW);
        buttonSelect.visible = false;
        buttonAuto.visible = false;
        buttonCalculate.visible = true;
        buttonCancel.visible = true;
        buttonStart.visible = false;
        state = State.SELECT;
    }

    public static int cancelCommand(CommandContext<FabricClientCommandSource> context) {
        cancel();
        context.getSource().sendFeedback(Text.of("Cancelled everything"));
        return 0;
    }

    public static void cancel() {
        Walk.stop();
        Xp.emergencyOff();
        auto = false;
        autoDelay = 0;
        fetched = false;
        retries = 0;
        retryWait = 0;
        waitTicks = 0;
        if (search != null) {
            search.cancel();
            search = null;
        }
        current = null;
        readyToEnchant = false;
        operations = null;
        selected.clear();
        if (textDisplay != null && buttonSelect != null) {
            hideText();
            buttonSelect.visible = true;
            buttonAuto.visible = true;
            buttonCalculate.visible = false;
            buttonCancel.visible = false;
            buttonStart.visible = false;
        }
        state = State.UNSET;
    }

    public static void calculate() {
        if (selected.size() < 2) {
            showText("Not enough items selected", Colors.RED);
            return;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        ClientPlayerEntity player = client.player;
        if (player == null) return;

        ScreenHandler handler = player.currentScreenHandler;
        if (handler == null) return;

        List<Enchant> collection = new ArrayList<>();
        Enchant mainItem = null;

        for (int slot : selected) {
            ItemStack stack = handler.getSlot(slot).getStack();
            Enchant item = Enchant.from(stack);
            collection.add(item);
            if (mainItem == null) mainItem = item;
        }

        boolean conflicts = false;

        Set<RegistryEntry<Enchantment>> ignoredEncs = new HashSet<>();
        for (int i = 0; i < collection.size() - 1; i++) {
            Enchant b = collection.get(i);
            if (b.enchantments().size() == 0) continue;

            boolean anyToItem = false;
            for (int j = i + 1; j < collection.size(); j++) {
                Enchant c = collection.get(j);
                for (RegistryEntry<Enchantment> d : b.enchantments().keySet()) {
                    boolean anyCompat = false;
                    for (RegistryEntry<Enchantment> e : c.enchantments().keySet()) {
                        if (d == e || MultiVersion.canCombine(d, e)) anyCompat = true;
                        if (d != e && !MultiVersion.canCombine(d, e)) {
                            if (b == mainItem) {
                                ignoredEncs.add(e);
                            }
                        }
                    }
                    if (!anyCompat) {
                        conflicts = true;
                        break;
                    }

                    if (d.value().isAcceptableItem(mainItem.item().getDefaultStack()) || mainItem.item() == Items.ENCHANTED_BOOK)
                        anyToItem = true;
                }
            }
            if (!anyToItem) {
                conflicts = true;
                break;
            }
        }

        if (conflicts) {
            showText("Some items are incompatible or useless", Colors.RED);
            return;
        }

        Map<RegistryEntry<Enchantment>, Map<Integer, List<Enchant>>> map = new HashMap<>();
        for (Enchant item : collection) {
            for (Map.Entry<RegistryEntry<Enchantment>, EMap> e : item.enchantments().entrySet()) {
                RegistryEntry<Enchantment> enc = e.getKey();
                int lvl = e.getValue().lvl();

                if (!map.containsKey(enc)) map.put(enc, new HashMap<>());
                Map<Integer, List<Enchant>> listMap = map.get(enc);
                if (!listMap.containsKey(lvl)) listMap.put(lvl, new ArrayList<>());
                listMap.get(lvl).add(item);
            }
        }

        Map<RegistryEntry<Enchantment>, Map<Integer, List<Enchant>>> trueMap = new HashMap<>();
        Map<RegistryEntry<Enchantment>, Integer> wasted = new HashMap<>();
        Map<RegistryEntry<Enchantment>, Integer> maxMap = new HashMap<>();
        for (Map.Entry<RegistryEntry<Enchantment>, Map<Integer, List<Enchant>>> e : map.entrySet()) {
            List<Enchant> en = e.getValue().values().stream().findFirst().orElseThrow();
            if (e.getValue().size() == 1 && en.size() == 1) {
                maxMap.put(e.getKey(), e.getValue().keySet().stream().toList().getFirst());
                continue;
            } else {
                trueMap.put(e.getKey(), e.getValue());
            }

            List<Integer> stack = new ArrayList<>();
            for (int i : e.getValue().entrySet().stream().flatMap(x -> x.getValue().stream().map(z -> x.getKey())).sorted().toList()) {
                stack.add(i);
                while (stack.size() > 1 && stack.getLast().equals(stack.get(stack.size() - 2)) && stack.getLast() < e.getKey().value().getMaxLevel()) {
                    int j = stack.removeLast();
                    stack.removeLast();
                    stack.add(j + 1);
                }
            }
            if (stack.size() > 1 && !ignoredEncs.contains(e.getKey())) {
                if (stack.getLast() == e.getKey().value().getMaxLevel()) {
                    wasted.put(e.getKey(), stack.subList(0, stack.size() - 1).stream().mapToInt(i -> i).min().orElse(0));
                } else {
                    showText(e.getKey().value() + " has wasted items", Colors.RED);
                    return;
                }
            }
            maxMap.put(e.getKey(), stack.getLast());
        }

        if (!ignoredEncs.isEmpty()) {
            for (Enchant enchant : collection) {
                if (ignoredEncs.containsAll(enchant.enchantments().keySet())) {
                    showText("Some items' every enchantment is ignored", Colors.RED);
                    return;
                }
            }
        }

        if (!wasted.isEmpty()) {
            for (Enchant enchant : collection) {
                if (enchant.enchantments().entrySet().stream().allMatch(e -> wasted.containsKey(e.getKey()) && e.getValue().lvl() <= wasted.get(e.getKey()))) {
                    showText("Some items' every enchantment is wasted", Colors.RED);
                    return;
                }
            }
        }

        List<Enchant> allItems = new ArrayList<>(collection.subList(1, collection.size()));
        allItems.sort(Comparator.comparingInt(e -> e.enchantments().values().stream().mapToInt(j -> j.lvl() * j.cost(e.item())).sum()));

        search = new Utils.ShapePool(collection.size(), allItems, trueMap, mainItem, ignoredEncs, maxMap);
        showText("Calculating...", Colors.BLUE);
        buttonSelect.visible = false;
        buttonAuto.visible = false;
        buttonCalculate.visible = false;
        buttonCancel.visible = true;
        buttonStart.visible = false;
        state = State.CALCULATE;
        opid = 0;
        sopid = 0;
        timer = 0;
        waitTicks = 0;
    }

    public static void start() {
        MinecraftClient client = MinecraftClient.getInstance();
        ClientPlayerEntity player = client.player;
        if (player == null) return;
        ScreenHandler handler = player.currentScreenHandler;

        List<EnchantedItem> outputs = operations.subList(opid, operations.size()).stream().map(AnvilItem::result).toList();
        List<EnchantedItem> inputs = operations.subList(opid, operations.size()).stream().flatMap(e -> Stream.of(e.target(), e.sacrifice())).filter(i -> outputs.stream().noneMatch(j -> j == i)).toList();
        Set<Integer> found = new HashSet<>();
        for (EnchantedItem inp : inputs) {
            int slot = IntStream.range(3, handler.getStacks().size()).boxed().filter(i -> !found.contains(i) && inp.matches(handler.getSlot(i).getStack())).findFirst().orElse(-1);
            if (slot == -1) {
                showText("Not all items for enchanting are present", Colors.RED);
                return;
            }
            found.add(slot);
        }

        showText("Enchanting, please don't use the mouse...", Colors.GREEN);
        buttonSelect.visible = false;
        buttonAuto.visible = false;
        buttonCalculate.visible = false;
        buttonCancel.visible = true;
        buttonStart.visible = false;
        state = State.EXEC;
    }

    public static void closeScreen() {
        if (state == State.UNSET || state == State.CALCULATE || state == State.EXEC || state == State.XP || state == State.SHULK) return;
        cancel();
    }

    private static void autoStartInner() {
        auto = true;
        fetched = false;
        AutoEnchanter.armInputWatch(); // keys already held now (walking to the station, alt-tab) must not stop us
        MinecraftClient mc = MinecraftClient.getInstance();
        anvilPos = null;
        noScreen = 0;
        retries = 0;
        retryWait = 0;
        if (mc.player != null) {
            Vec3d spot = Walk.savedSpot(mc.player); // the station of an earlier session, if we still stand there
            Walk.setHome(spot != null ? spot : new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ()));
        }
        if (mc.world != null && mc.crosshairTarget != null && mc.crosshairTarget.getType() == HitResult.Type.BLOCK) {
            BlockPos look = ((BlockHitResult) mc.crosshairTarget).getBlockPos();
            if (mc.world.getBlockState(look).isIn(BlockTags.ANVIL)) anvilPos = look;
        }
        if (anvilPos == null && mc.player != null) anvilPos = Walk.savedAnvil(mc.player);
        if (anvilPos == null && mc.world != null && mc.player != null) { // not looking at it: use the nearest anvil
            double best = 6.0 * 6.0;
            for (BlockPos pos : BlockPos.iterateOutwards(mc.player.getBlockPos(), 5, 4, 5)) {
                if (!mc.world.getBlockState(pos).isIn(BlockTags.ANVIL)) continue;
                double d = mc.player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos));
                if (d < best) { best = d; anvilPos = pos.toImmutable(); }
            }
        }
        if (anvilPos != null) Walk.remember(Walk.home(), anvilPos);
        Shulk.newRun();
        donePieces = 0;
        java.util.Arrays.fill(bucketMs, 0L);
        startMs = System.currentTimeMillis();
        if (!autoNext()) noSet();
    }

    /** No complete set in the inventory: fetch from the shulkers once, otherwise finish. */
    private static void noSet() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!fetched && Shulk.available(client)) {
            fetched = true;
            Shulk.begin();
            state = State.SHULK;
            showText("Fetching items from shulkers...", Colors.GREEN);
            return;
        }
        boolean wasFetched = fetched;
        summary(wasFetched ? "Stopped" : "Finished");
        auto = false;
        fetched = false;
        showText(wasFetched ? "Could not assemble a set after fetching" : "All done", wasFetched ? Colors.RED : Colors.GREEN);
    }

    public static void tick() {
        try {
            boolean down = AutoEnchanter.stopKeyDown();
            boolean tapped = down && !stopHeld;
            stopHeld = down;
            if (tapped && (auto || state != State.UNSET || !selected.isEmpty())) {
                boolean wasRunning = auto || state == State.XP || state == State.SHULK;
                if (wasRunning) summary("Stopped");
                cancel();
                ClientPlayerEntity p = MinecraftClient.getInstance().player;
                if (p != null) p.sendMessage(Text.literal("Auto set stopped").formatted(Formatting.AQUA), false);
                return;
            }
            if (auto && AutoEnchanter.userInput()) { // the player took over: step back at once
                summary("Stopped");
                cancel();
                ClientPlayerEntity p = MinecraftClient.getInstance().player;
                if (p != null) p.sendMessage(Text.literal("Auto set stopped (your input)").formatted(Formatting.AQUA), false);
                return;
            }
            Xp.guard(); // if a stop left a lever of ours on, keep clicking until it is really off
            tickInner();
        } catch (Throwable e) {
            fail(e);
        }
    }

    private static boolean stopHeld = false;
    private static int retries = 0;   // automatic second tries after a recoverable failure
    private static int retryWait = 0;

    /** A failed shulker trip is simply started again a few times (lag, a box that did not open, a full inventory). */
    private static boolean retryShulk() {
        if (!auto || retries >= 2 || Shulk.error().startsWith("Stopped")) return false;
        retries++;
        retryWait = Tuning.jit(60);
        Shulk.begin();
        AutoEnchanter.LOGGER.warn("Shulker trip failed ({}), trying again", Shulk.error());
        if (textDisplay != null) showText("Shulker boxes: trying again...", Colors.YELLOW);
        return true;
    }

    /** A failed XP trip: switch our lever off first, wait, then start over. At most twice. */
    private static boolean retryXp() {
        if (!auto || retries >= 2) return false;
        retries++;
        Xp.emergencyOff(); // never wait the retry pause with the farm still running
        retryWait = Tuning.jit(60);
        Xp.resume();
        AutoEnchanter.LOGGER.warn("XP trip failed ({}), trying again", Xp.error());
        if (textDisplay != null) showText("Getting XP: trying again...", Colors.YELLOW);
        return true;
    }

    public static void autoStart() {
        try {
            autoStartInner();
        } catch (Throwable e) {
            fail(e);
        }
    }

    /** Any error in the auto part: stop it, put the reason in the chat and the log, but never crash the game. */
    private static void fail(Throwable e) {
        AutoEnchanter.LOGGER.error("Auto set failed", e);
        try {
            cancel();
        } catch (Throwable ignored) {
            auto = false;
            state = State.UNSET;
        }
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null) return;
        p.sendMessage(Text.literal("Auto set error: " + e.getClass().getName() + ": " + e.getMessage()).formatted(Formatting.RED), false);
        StackTraceElement[] st = e.getStackTrace();
        for (int i = 0; i < Math.min(4, st.length); i++) {
            p.sendMessage(Text.literal("  at " + st[i]).formatted(Formatting.RED), false);
        }
    }

    /** The anvil screen closed while auto was running: the anvil broke (open another one) or the player pressed ESC (stop). */
    private static void screenClosed(MinecraftClient client, State resume) {
        boolean broke = anvilPos != null && client.world != null && !client.world.getBlockState(anvilPos).isIn(BlockTags.ANVIL);
        if (!broke) {
            summary("Stopped (screen closed)");
            cancel();
            return;
        }
        afterXp = resume;
        Xp.beginReopen();
        state = State.XP;
    }

    /** If we are ahead of the target pace, rest a random part of the slack so the pieces are spread evenly. */
    private static int paceExtraTicks() {
        long slack = (long) donePieces * Tuning.TARGET_MS_PER_PIECE - (System.currentTimeMillis() - startMs);
        if (slack <= 0) return 0;
        double pause = Math.min(slack, Tuning.MAX_PACE_PAUSE_MS) * (0.4 + Math.random() * 0.6);
        return (int) (pause / 50.0);
    }

    /** Chat line with pieces, time, and where the time went, to measure speed in game. */
    static void summary(String head) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null || donePieces == 0) return;
        long ms = Math.max(1, System.currentTimeMillis() - startMs);
        long s = ms / 1000;
        p.sendMessage(Text.literal(head + ": " + donePieces + " pieces in " + (s / 60) + ":" + String.format("%02d", s % 60)
            + " (" + String.format("%.1f", s / (double) donePieces) + " s per piece)").formatted(Formatting.AQUA), false);
        p.sendMessage(Text.literal("Time: XP " + (100 * bucketMs[State.XP.ordinal()] / ms) + "%, shulkers "
            + (100 * bucketMs[State.SHULK.ordinal()] / ms) + "%, anvil " + (100 * bucketMs[State.EXEC.ordinal()] / ms)
            + "%, calculating/pauses " + (100 * (bucketMs[State.UNSET.ordinal()] + bucketMs[State.CALCULATE.ordinal()]) / ms) + "%")
            .formatted(Formatting.AQUA), false);
    }

    private static boolean autoNext() {
        ClientPlayerEntity player = MinecraftClient.getInstance().player;
        if (player == null) return false;
        List<Integer> picked = AutoSet.next(player.currentScreenHandler);
        if (picked == null) return false;
        selected.clear();
        selected.addAll(picked);
        fetched = false;
        calculate();
        if (state != State.CALCULATE) { // calculate() refused: show its message, stop
            auto = false;
            return true;
        }
        return true;
    }

    private static void tickInner() {
        if (auto) bucketMs[Math.min(state.ordinal(), bucketMs.length - 1)] += 50;
        MinecraftClient mcl = MinecraftClient.getInstance();
        if (mcl.player == null) { // left the world: stop everything, do not resume by surprise later
            if (auto || state != State.UNSET) cancel();
            return;
        }
        if (autoDelay > 0 && state == State.UNSET) {
            if (!(mcl.currentScreen instanceof AnvilScreen)) {
                if (auto && ++noScreen > 10) { noScreen = 0; screenClosed(mcl, State.UNSET); }
                return;
            }
            noScreen = 0;
            if (--autoDelay == 0 && !autoNext()) noSet();
            return;
        }
        if (state == State.UNSET || state == State.SELECT) return;

        MinecraftClient client = MinecraftClient.getInstance();
        ClientPlayerInteractionManager manager = client.interactionManager;
        ClientPlayerEntity player = client.player;
        if (player == null || manager == null) return;
        ScreenHandler handler = player.currentScreenHandler;

        if (state == State.CALCULATE) {
            if (search == null) { cancel(); return; }
            if (search.working()) {
                current = search.peek();
                return;
            }

            FilledShape m = search.getBestShape();
            enchantCost = search.getMinCost();

            if (m == null) {
                boolean wasAuto = auto;
                cancel();
                showText("Couldn't find a tree", Colors.RED);
                if (wasAuto || !(client.currentScreen instanceof AnvilScreen)) {
                    player.sendMessage(Text.literal("Couldn't find a tree").formatted(Formatting.RED), false);
                }
                return;
            }

            readyToEnchant = true;
            operations = m.execute();

            ready();
            if (auto) {
                start();
                if (state != State.EXEC) { // an item for this combine is missing: stop instead of hanging
                    auto = false;
                    summary("Stopped");
                }
            } else if (!(client.currentScreen instanceof AnvilScreen)) {
                player.sendMessage(Text.literal("Can enchant for " + enchantCost + " lvls").formatted(Formatting.GREEN), false);
            }

        } else if (state == State.SHULK) {
            if (retryWait > 0) { retryWait--; return; }
            Shulk.Result r = Shulk.tick(client);
            if (r == Shulk.Result.DONE) {
                retries = 0;
                state = State.UNSET;
                autoDelay = Tuning.jit(Tuning.AFTER_SHULK_DELAY);
            } else if (r == Shulk.Result.NONE) {
                summary("All done");
                cancel();
                player.sendMessage(Text.literal("No more plain armor in the shulker boxes").formatted(Formatting.GREEN), false);
            } else if (r == Shulk.Result.FAIL) {
                if (retryShulk()) return;
                summary("Stopped");
                cancel();
                player.sendMessage(Text.literal(Shulk.error()).formatted(Formatting.RED), false);
            }

        } else if (state == State.XP) {
            if (retryWait > 0) { retryWait--; return; }
            Xp.Result r = Xp.tick(client);
            if (r == Xp.Result.DONE) {
                retries = 0;
                state = afterXp;
                afterXp = State.EXEC;
                sopid = 0;
                timer = 0;
                if (state == State.EXEC) showText("Enchanting, please don't use the mouse...", Colors.GREEN);
            } else if (r == Xp.Result.FAIL) {
                if (retryXp()) return;
                cancel();
                player.sendMessage(Text.literal(Xp.error()).formatted(Formatting.RED), false);
            }

        } else if (state == State.EXEC) {
            if (!(client.currentScreen instanceof AnvilScreen)) {
                sopid = 0;
                if (auto && ++noScreen > 10) { noScreen = 0; screenClosed(client, State.EXEC); }
                return;
            }
            noScreen = 0;
            if (operations == null || opid < 0 || opid >= operations.size()) { cancel(); return; }

            if (timer < gate) {
                timer++;
                return;
            }
            timer = 0;
            gate = Tuning.cadence(Tuning.ANVIL_STEP_TICKS);
            waitTicks++;

            AnvilItem current = operations.get(opid);
            int cost = current.result().cost() - current.sacrifice().cost() - current.target().cost();
            if (!player.isInCreativeMode() && player.experienceLevel < cost) {
                if (auto) {
                    int target = cost;
                    for (int k = 1; k < Tuning.XP_LOOKAHEAD_OPS && opid + k < operations.size(); k++) {
                        AnvilItem nx = operations.get(opid + k);
                        target += nx.result().cost() - nx.sacrifice().cost() - nx.target().cost();
                    }
                    afterXp = State.EXEC;
                    Xp.begin(Math.max(cost, Math.min(target, Tuning.XP_MAX_LEVEL)));
                    state = State.XP;
                    return;
                }
                showText("Not enough levels for the current combo, needed: " + cost, Colors.RED);
                return;
            }

            if (sopid == 0) {
                EnchantedItem item = current.target();
                if (item.matches(handler.getSlot(0).getStack())) {
                    sopid = 1;
                    waitTicks = 0;
                    return;
                }
                int slot = IntStream.range(3, handler.getStacks().size()).boxed().filter(i -> item.matches(handler.getSlot(i).getStack())).findFirst().orElse(-1);
                if (slot == -1) { notFound(player, "the armor piece for this step is not in the inventory"); return; }
                waitTicks = 0;
                manager.clickSlot(handler.syncId, slot, 0, SlotActionType.QUICK_MOVE, player);

            } else if (sopid == 1) {
                EnchantedItem item = current.sacrifice();
                if (item.matches(handler.getSlot(1).getStack())) {
                    sopid = 2;
                    waitTicks = 0;
                    return;
                }
                int slot = IntStream.range(3, handler.getStacks().size()).boxed().filter(i -> item.matches(handler.getSlot(i).getStack())).findFirst().orElse(-1);
                if (slot == -1) { notFound(player, "the book for this step is not in the inventory"); return; }
                waitTicks = 0;
                manager.clickSlot(handler.syncId, slot, 0, SlotActionType.QUICK_MOVE, player);

            } else if (sopid == 2) {
                EnchantedItem item = current.result();
                if (!item.matches(handler.getSlot(2).getStack())) {
                    notFound(player, "the anvil did not produce the expected result");
                    return;
                }
                waitTicks = 0;
                manager.clickSlot(handler.syncId, 2, 0, SlotActionType.QUICK_MOVE, player);

                timer = -Tuning.cadence(Tuning.ANVIL_AFTER_OP_TICKS);
                opid++;
                sopid = 0;
                waitTicks = 0;
                if (opid == operations.size()) {
                    boolean wasAuto = auto;
                    cancel();
                    showText("Done", Colors.GREEN);
                    if (wasAuto) {
                        auto = true;
                        AutoEnchanter.armInputWatch();
                        retries = 0;
                        donePieces++;
                        autoDelay = Tuning.jit(Tuning.AFTER_PIECE_DELAY) + paceExtraTicks();
                    }
                }
            }
        }
    }

    private static int opid = 0;
    private static int sopid = 0;
    private static int timer = 0;
    private static int gate = 2;
    private static int waitTicks = 0; // gated steps a slot has been waiting for its item

    /** A step of the anvil work cannot find its item: give the inventory a moment to update, then stop with a clear reason. */
    private static void notFound(ClientPlayerEntity player, String what) {
        if (waitTicks <= 24) return;
        waitTicks = 0;
        if (auto) {
            summary("Stopped");
            cancel();
            player.sendMessage(Text.literal("Auto set stopped: " + what).formatted(Formatting.RED), false);
        } else {
            showText(what, Colors.RED);
        }
    }


    private static void showText(String text, int color) {
        if (textDisplay == null) return; // no anvil screen open: nothing to write on
        textDisplay.setMessage(Text.literal(text).setStyle(Style.EMPTY.withColor(color)));
        textDisplay.visible = true;
    }

    private static void hideText() {
        if (textDisplay != null) textDisplay.visible = false;
    }

    public static Shape getShape() {
        if (state != State.CALCULATE || current == null) return null;
        return current.current();
    }

    public static double getProgress() {
        if (state != State.CALCULATE) return -1;
        if (current == null || current.total() <= 0) return 0;
        return (double) current.index() / current.total();
    }

    public static State getState() {
        return state;
    }

    public enum State {UNSET, SELECT, CALCULATE, EXEC, XP, SHULK}

    public static List<Integer> getSelected() {
        if (state != State.SELECT) return Collections.emptyList();
        return selected;
    }

    public static void toggleSelection(int slot) {
        if (selected.contains(slot)) selected.remove((Object) slot);
        else selected.add(slot);
    }
}
