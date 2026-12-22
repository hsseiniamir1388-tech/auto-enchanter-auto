package dev.gxlg.autoenchanter;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.util.DyeColor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Recipe + finding the right items in the inventory for the "Auto set" button. */
public final class AutoSet {
    private AutoSet() {}

    /** Change the recipe here. Format: enchantment id : level. */
    public static List<String> recipe(String kind) {
        return switch (kind) {
            case "helmet", "chestplate" -> List.of("mending:1", "unbreaking:3", "protection:4");
            case "leggings", "boots" -> List.of("mending:1", "unbreaking:3", "blast_protection:4");
            default -> null;
        };
    }

    /** true: armor only from plain (uncoloured) shulkers, books only from the colour below. false: colours are ignored. */
    public static final boolean STRICT_COLORS = true;

    /** Which shulker colour holds which book. null = any colour. Change here if your colours differ. */
    public static DyeColor bookColor(String enchantId) {
        return switch (enchantId) {
            case "mending" -> DyeColor.YELLOW;
            case "unbreaking" -> DyeColor.WHITE;
            case "protection" -> DyeColor.RED;
            case "blast_protection" -> DyeColor.PINK;
            default -> null;
        };
    }

    private static final String[] KINDS = {"helmet", "chestplate", "leggings", "boots"};

    static int level(ItemStack st, boolean stored, String id) {
        ItemEnchantmentsComponent c = st.get(stored ? DataComponentTypes.STORED_ENCHANTMENTS : DataComponentTypes.ENCHANTMENTS);
        if (c == null) return 0;
        for (var e : c.getEnchantmentEntries()) {
            String path = e.getKey().getKey().map(k -> k.getValue().getPath()).orElse("?");
            if (path.equals(id)) return e.getIntValue();
        }
        return 0;
    }

    static int count(ItemStack st, boolean stored) {
        ItemEnchantmentsComponent c = st.get(stored ? DataComponentTypes.STORED_ENCHANTMENTS : DataComponentTypes.ENCHANTMENTS);
        return c == null ? 0 : c.getEnchantmentEntries().size();
    }

    static String kindOf(ItemStack st) {
        if (st.isEmpty() || st.isOf(Items.ENCHANTED_BOOK)) return null;
        String id = net.minecraft.registry.Registries.ITEM.getId(st.getItem()).getPath();
        for (String k : KINDS) if (id.endsWith("_" + k)) return k;
        return null;
    }

    /** Slot ids (armor piece first, then its books) of the next complete set, or null if there is none. */
    public static List<Integer> next(ScreenHandler h) {
        for (int i = 3; i < h.slots.size(); i++) {
            ItemStack piece = h.getSlot(i).getStack();
            String kind = kindOf(piece);
            if (kind == null || count(piece, false) != 0) continue;
            List<Integer> picked = new ArrayList<>();
            picked.add(i);
            Set<Integer> used = new HashSet<>();
            for (String spec : recipe(kind)) {
                String id = spec.substring(0, spec.indexOf(':'));
                int lvl = Integer.parseInt(spec.substring(spec.indexOf(':') + 1));
                int found = -1;
                for (int j = 3; j < h.slots.size() && found < 0; j++) {
                    ItemStack b = h.getSlot(j).getStack();
                    if (!used.contains(j) && b.isOf(Items.ENCHANTED_BOOK) && count(b, true) == 1 && level(b, true, id) == lvl) found = j;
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
