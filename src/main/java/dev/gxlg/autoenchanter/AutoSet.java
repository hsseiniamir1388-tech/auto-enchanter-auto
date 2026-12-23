package dev.gxlg.autoenchanter;

import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Recipe (from the config file) + finding the right items in the inventory for the "Auto set" button. */
public final class AutoSet {
    private AutoSet() {}

    /** Recipes come from config/auto-enchanter.json. Format per entry: enchantment id : level. */
    public static List<String> recipe(String kind) {
        return kind == null ? null : Config.RECIPES.get(kind);
    }

    static final String[] KINDS = {"boots", "leggings", "chestplate", "helmet"};

    /** Only used when strictColors is on: which shulker colour holds which book. null = any colour. */
    public static net.minecraft.util.DyeColor bookColor(String enchantId) {
        return switch (enchantId) {
            case "mending" -> net.minecraft.util.DyeColor.YELLOW;
            case "unbreaking" -> net.minecraft.util.DyeColor.WHITE;
            case "protection" -> net.minecraft.util.DyeColor.RED;
            case "blast_protection" -> net.minecraft.util.DyeColor.PINK;
            default -> null;
        };
    } // working order

    static String id(String spec) { return spec.substring(0, spec.indexOf(':')); }

    static int lvl(String spec) { return Integer.parseInt(spec.substring(spec.indexOf(':') + 1)); }

    static int level(ItemStack st, boolean stored, String id) {
        ItemEnchantmentsComponent c = EnchantmentHelper.getEnchantments(st);
        if (c == null) return 0;
        for (var e : c.getEnchantmentEntries()) {
            String path = e.getKey().getKey().map(k -> k.getValue().getPath()).orElse("?");
            if (path.equals(id)) return e.getIntValue();
        }
        return 0;
    }

    static int count(ItemStack st, boolean stored) {
        ItemEnchantmentsComponent c = EnchantmentHelper.getEnchantments(st);
        return c == null ? 0 : c.getEnchantmentEntries().size();
    }

    static String kindOf(ItemStack st) {
        if (st.isEmpty() || st.isOf(Items.ENCHANTED_BOOK)) return null;
        String id = net.minecraft.registry.Registries.ITEM.getId(st.getItem()).getPath();
        for (String k : KINDS) if (id.endsWith("_" + k)) return k;
        return null;
    }

    /** true when the armor piece has every enchantment its recipe asks for, at the wanted level or higher. */
    static boolean complete(ItemStack st) {
        String kind = kindOf(st);
        List<String> r = recipe(kind);
        if (r == null) return false;
        for (String s : r) if (level(st, false, id(s)) < lvl(s)) return false;
        return true;
    }

    /**
     * true when the piece is worth taking: right kind, not finished yet, and every enchantment already on it
     * is a finished recipe step (raw armor has none). Anything else is left in the box for the algorithm's safety.
     */
    static boolean usablePiece(ItemStack st) {
        String kind = kindOf(st);
        List<String> r = recipe(kind);
        if (r == null || complete(st)) return false;
        ItemEnchantmentsComponent c = EnchantmentHelper.getEnchantments(st);
        if (c == null) return true;
        for (var e : c.getEnchantmentEntries()) {
            String path = e.getKey().getKey().map(k -> k.getValue().getPath()).orElse("?");
            boolean ok = false;
            for (String s : r) if (id(s).equals(path) && e.getIntValue() == lvl(s)) ok = true;
            if (!ok) return false;
        }
        return true;
    }

    /** "id:level" when the stack is an enchanted book with exactly one enchantment, else null. */
    static String bookSpec(ItemStack st) {
        if (!st.isOf(Items.ENCHANTED_BOOK) || count(st, true) != 1) return null;
        ItemEnchantmentsComponent c = EnchantmentHelper.getEnchantments(st);
        if (c == null) return null;
        for (var e : c.getEnchantmentEntries()) {
            String path = e.getKey().getKey().map(k -> k.getValue().getPath()).orElse("?");
            return path + ":" + e.getIntValue();
        }
        return null;
    }

    /** Slot ids (armor piece first, then the books still missing for it) of the next complete set, or null if there is none. */
    public static List<Integer> next(ScreenHandler h) {
        for (String wanted : KINDS) for (int i = 3; i < h.slots.size(); i++) {
            ItemStack piece = h.getSlot(i).getStack();
            if (!wanted.equals(kindOf(piece)) || !usablePiece(piece)) continue;
            List<Integer> picked = new ArrayList<>();
            picked.add(i);
            Set<Integer> used = new HashSet<>();
            for (String spec : recipe(kindOf(piece))) {
                String id = id(spec);
                int lvl = lvl(spec);
                if (level(piece, false, id) >= lvl) continue; // already on the piece, no book needed for it
                int found = -1;
                for (int j = 3; j < h.slots.size() && found < 0; j++) {
                    ItemStack b = h.getSlot(j).getStack();
                    if (!used.contains(j) && spec.equals(bookSpec(b))) found = j;
                }
                if (found < 0) { picked = null; break; }
                used.add(found);
                picked.add(found);
            }
            if (picked != null) return picked;
        }
        return null;
    }
}
