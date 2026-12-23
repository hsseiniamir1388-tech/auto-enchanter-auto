package dev.gxlg.autoenchanter;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Settings in config/auto-enchanter.json. Right now the recipes: which enchantments (id:level) each armor
 * kind needs. Missing entries or a missing file fall back to the defaults and write the file once.
 */
public final class Config {
    private Config() {}

    public static final Map<String, List<String>> RECIPES = new LinkedHashMap<>();
    /** false: boxes are judged only by content. true: also by colour (armor plain, books by AutoSet.bookColor). */
    public static boolean STRICT_COLORS = false;

    private static final String[] KINDS = {"helmet", "chestplate", "leggings", "boots"};

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("auto-enchanter.json");
    }

    private static void defaults() {
        RECIPES.clear();
        RECIPES.put("helmet", List.of("mending:1", "unbreaking:3", "protection:4"));
        RECIPES.put("chestplate", List.of("mending:1", "unbreaking:3", "protection:4"));
        RECIPES.put("leggings", List.of("mending:1", "unbreaking:3", "blast_protection:4"));
        RECIPES.put("boots", List.of("mending:1", "unbreaking:3", "blast_protection:4"));
    }

    public static void load() {
        defaults();
        STRICT_COLORS = false;
        try {
            Path f = file();
            if (!Files.exists(f)) { save(); return; }
            JsonElement root = JsonParser.parseString(Files.readString(f));
            if (!root.isJsonObject()) return;
            JsonObject obj = root.getAsJsonObject();
            if (obj.has("strictColors") && obj.get("strictColors").isJsonPrimitive()) STRICT_COLORS = obj.get("strictColors").getAsBoolean();
            JsonObject recipes = obj.getAsJsonObject("recipes");
            if (recipes == null) return;
            for (String kind : KINDS) {
                if (!recipes.has(kind) || !recipes.get(kind).isJsonArray()) continue;
                List<String> list = new ArrayList<>();
                for (JsonElement e : recipes.getAsJsonArray(kind)) {
                    if (e.isJsonPrimitive() && looksLikeSpec(e.getAsString())) list.add(e.getAsString().trim());
                }
                if (!list.isEmpty()) RECIPES.put(kind, list);
            }
        } catch (Exception e) {
            AutoEnchanter.LOGGER.warn("Could not read the config, using the default recipes: {}", e.toString());
        }
    }

    private static boolean looksLikeSpec(String s) {
        int i = s.indexOf(':');
        if (i <= 0 || i == s.length() - 1) return false;
        try { return Integer.parseInt(s.substring(i + 1).trim()) > 0; } catch (NumberFormatException e) { return false; }
    }

    private static void save() {
        try {
            JsonObject recipes = new JsonObject();
            for (Map.Entry<String, List<String>> e : RECIPES.entrySet()) {
                JsonArray arr = new JsonArray();
                for (String s : e.getValue()) arr.add(s);
                recipes.add(e.getKey(), arr);
            }
            JsonObject root = new JsonObject();
            root.addProperty("strictColors", STRICT_COLORS);
            root.add("recipes", recipes);
            Path f = file();
            Files.createDirectories(f.getParent());
            Files.writeString(f, new GsonBuilder().setPrettyPrinting().create().toJson(root));
        } catch (Exception e) {
            AutoEnchanter.LOGGER.warn("Could not write the config: {}", e.toString());
        }
    }
}
