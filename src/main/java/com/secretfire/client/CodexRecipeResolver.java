package com.secretfire.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.secretfire.item.SecretFireItems;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.display.FurnaceRecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Resolves crafting and smelting recipes for Codex entries directly from Minecraft's live RecipeManager
 * when an integrated server is present, falling back cleanly to bundled mod recipe JSON definitions
 * on dedicated multiplayer clients where full recipe inputs are not mirrored client-side.
 */
public final class CodexRecipeResolver {
    public record CodexRecipeView(
            boolean smelting,
            int width,
            int height,
            List<List<ItemStack>> slots,
            ItemStack output,
            String stationLabel
    ) {
        public ItemStack pickSlotStack(int slotIndex, long elapsedMs) {
            if (slotIndex < 0 || slotIndex >= slots.size()) {
                return ItemStack.EMPTY;
            }
            List<ItemStack> variants = slots.get(slotIndex);
            if (variants == null || variants.isEmpty()) {
                return ItemStack.EMPTY;
            }
            if (variants.size() == 1) {
                return variants.get(0);
            }
            int idx = (int) ((Math.max(0L, elapsedMs) / 1100L) % variants.size());
            return variants.get(idx);
        }
    }

    private static final String[] BUNDLED_RECIPE_FILES = {
            "basalt_alloy_bricks.json",
            "chemical_heat_pack.json",
            "chemical_heat_pack_from_gland.json",
            "chiseled_cryo_monolith.json",
            "cinder_crest.json",
            "cryo_crystal_lamp.json",
            "ember_codex.json",
            "ember_compass.json",
            "ember_lantern.json",
            "field_heater.json",
            "gray_wool_from_acoustic_chitin.json",
            "gunpowder_from_sulfur_and_carbon.json",
            "iron_trapdoor_from_sulfide_plate.json",
            "kinetic_boots.json",
            "plated_iridium_panel.json",
            "plated_iridium_panel_from_sulfide_plate.json",
            "pressure_crystal.json",
            "pyrite_ingot_from_blasting_raw_pyrite.json",
            "pyrite_ingot_from_smelting_raw_pyrite.json",
            "pyrite_reduction_from_crater.json",
            "rift_scanner.json",
            "sculk_sensor_from_acoustic_chitin.json",
            "singularity_aegis_chestplate.json",
            "singularity_catalyst.json",
            "soul_torch_from_sulfur_and_carbon.json",
            "star_iron_ingot_from_blasting_raw_star_iron.json",
            "star_iron_ingot_from_smelting_raw_star_iron.json",
            "star_iron_sword.json",
            "star_iron_synthesis_from_crater.json",
            "tectonic_maul.json",
            "thermal_boots.json",
            "thermal_chestplate.json",
            "thermal_helmet.json",
            "thermal_leggings.json",
            "thermal_stabilizer.json",
            "thermic_cutter.json",
            "thermonite_beacon_lamp.json"
    };

    private static Map<Item, List<CodexRecipeView>> cachedBundledByResult = null;

    private CodexRecipeResolver() {
    }

    public static List<CodexRecipeView> resolveAllForItem(Minecraft mc, Item targetItem) {
        if (targetItem == null || targetItem == Items.AIR) {
            return List.of();
        }
        List<CodexRecipeView> found = resolveViaRecipeManager(mc, targetItem);
        if (!found.isEmpty()) {
            return found;
        }
        Map<Item, List<CodexRecipeView>> bundled = getOrLoadBundledRecipes();
        return bundled.getOrDefault(targetItem, List.of());
    }

    private static List<CodexRecipeView> resolveViaRecipeManager(Minecraft mc, Item targetItem) {
        if (mc == null || !mc.hasSingleplayerServer() || mc.getSingleplayerServer() == null || mc.level == null) {
            return List.of();
        }
        RecipeManager rm = mc.getSingleplayerServer().getRecipeManager();
        if (rm == null) {
            return List.of();
        }
        ContextMap ctx = SlotDisplayContext.fromLevel(mc.level);
        List<CodexRecipeView> crafting = new ArrayList<>();
        List<CodexRecipeView> cooking = new ArrayList<>();

        for (RecipeHolder<?> holder : rm.getRecipes()) {
            List<RecipeDisplay> displays = holder.value().display();
            if (displays == null || displays.isEmpty()) {
                continue;
            }
            for (RecipeDisplay display : displays) {
                ItemStack result = display.result().resolveForFirstStack(ctx);
                if (result.isEmpty() || !result.is(targetItem)) {
                    continue;
                }
                if (display instanceof ShapedCraftingRecipeDisplay shaped) {
                    int w = Mth.clamp(shaped.width(), 1, 3);
                    int h = Mth.clamp(shaped.height(), 1, 3);
                    List<List<ItemStack>> grid = createEmptyGrid();
                    List<SlotDisplay> ingredients = shaped.ingredients();
                    for (int r = 0; r < h; r++) {
                        for (int c = 0; c < w; c++) {
                            int srcIdx = r * w + c;
                            if (srcIdx < ingredients.size()) {
                                List<ItemStack> stacks = ingredients.get(srcIdx).resolveForStacks(ctx);
                                grid.set(r * 3 + c, stacks != null ? stacks : List.of());
                            }
                        }
                    }
                    crafting.add(new CodexRecipeView(false, w, h, grid, result.copy(), "codex.secretfire.station.crafting_table"));
                } else if (display instanceof ShapelessCraftingRecipeDisplay shapeless) {
                    List<List<ItemStack>> grid = createEmptyGrid();
                    List<SlotDisplay> ingredients = shapeless.ingredients();
                    for (int i = 0; i < Math.min(9, ingredients.size()); i++) {
                        List<ItemStack> stacks = ingredients.get(i).resolveForStacks(ctx);
                        grid.set(i, stacks != null ? stacks : List.of());
                    }
                    crafting.add(new CodexRecipeView(false, 3, 3, grid, result.copy(), "codex.secretfire.station.shapeless"));
                } else if (display instanceof FurnaceRecipeDisplay furnace) {
                    List<ItemStack> inputStacks = furnace.ingredient().resolveForStacks(ctx);
                    if (inputStacks != null && !inputStacks.isEmpty()) {
                        String idPath = holder.id().identifier().getPath();
                        String station = idPath.contains("blasting") ? "codex.secretfire.station.blast_furnace" : "codex.secretfire.station.furnace";
                        cooking.add(new CodexRecipeView(true, 1, 1, List.of(inputStacks), result.copy(), station));
                    }
                }
            }
        }

        List<CodexRecipeView> ordered = new ArrayList<>(crafting.size() + cooking.size());
        ordered.addAll(crafting);
        ordered.addAll(cooking);
        return ordered;
    }

    private static synchronized Map<Item, List<CodexRecipeView>> getOrLoadBundledRecipes() {
        if (cachedBundledByResult != null) {
            return cachedBundledByResult;
        }
        Map<Item, List<CodexRecipeView>> map = new HashMap<>();
        for (String fileName : BUNDLED_RECIPE_FILES) {
            String path = "/data/secretfire/recipe/" + fileName;
            try (InputStream stream = CodexRecipeResolver.class.getResourceAsStream(path)) {
                if (stream == null) {
                    continue;
                }
                JsonObject root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                CodexRecipeView view = parseRecipeJson(fileName, root);
                if (view != null && !view.output().isEmpty()) {
                    List<CodexRecipeView> list = map.computeIfAbsent(view.output().getItem(), k -> new ArrayList<>());
                    if (!view.smelting()) {
                        int insertIdx = 0;
                        while (insertIdx < list.size() && !list.get(insertIdx).smelting()) {
                            insertIdx++;
                        }
                        list.add(insertIdx, view);
                    } else {
                        list.add(view);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        cachedBundledByResult = map;
        return cachedBundledByResult;
    }

    private static CodexRecipeView parseRecipeJson(String fileName, JsonObject root) {
        if (!root.has("type") || !root.has("result")) {
            return null;
        }
        String type = root.get("type").getAsString();
        JsonObject resObj = root.getAsJsonObject("result");
        if (!resObj.has("id")) {
            return null;
        }
        Item outItem = resolveItemId(resObj.get("id").getAsString());
        if (outItem == Items.AIR) {
            return null;
        }
        int count = resObj.has("count") ? Math.max(1, resObj.get("count").getAsInt()) : 1;
        ItemStack outStack = new ItemStack(outItem, count);

        if ("minecraft:crafting_shaped".equals(type) && root.has("pattern") && root.has("key")) {
            JsonArray pattern = root.getAsJsonArray("pattern");
            JsonObject keyObj = root.getAsJsonObject("key");
            List<List<ItemStack>> grid = createEmptyGrid();
            int h = Math.min(3, pattern.size());
            int w = 1;
            for (int r = 0; r < h; r++) {
                String rowStr = pattern.get(r).getAsString();
                w = Math.max(w, Math.min(3, rowStr.length()));
                for (int c = 0; c < Math.min(3, rowStr.length()); c++) {
                    char ch = rowStr.charAt(c);
                    if (ch != ' ') {
                        String keyStr = String.valueOf(ch);
                        if (keyObj.has(keyStr)) {
                            grid.set(r * 3 + c, resolveIngredientJson(keyObj.get(keyStr)));
                        }
                    }
                }
            }
            return new CodexRecipeView(false, w, h, grid, outStack, "codex.secretfire.station.crafting_table");
        }

        if ("minecraft:crafting_shapeless".equals(type) && root.has("ingredients")) {
            JsonArray ingredients = root.getAsJsonArray("ingredients");
            List<List<ItemStack>> grid = createEmptyGrid();
            for (int i = 0; i < Math.min(9, ingredients.size()); i++) {
                grid.set(i, resolveIngredientJson(ingredients.get(i)));
            }
            return new CodexRecipeView(false, 3, 3, grid, outStack, "codex.secretfire.station.shapeless");
        }

        if (("minecraft:smelting".equals(type) || "minecraft:blasting".equals(type)) && root.has("ingredient")) {
            List<ItemStack> inputs = resolveIngredientJson(root.get("ingredient"));
            if (!inputs.isEmpty()) {
                String label = "minecraft:blasting".equals(type) ? "codex.secretfire.station.blast_furnace" : "codex.secretfire.station.furnace";
                return new CodexRecipeView(true, 1, 1, List.of(inputs), outStack, label);
            }
        }
        return null;
    }

    private static List<ItemStack> resolveIngredientJson(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return List.of();
        }
        List<ItemStack> list = new ArrayList<>();
        if (element.isJsonPrimitive()) {
            appendIngredientToken(element.getAsString(), list);
        } else if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                list.addAll(resolveIngredientJson(child));
            }
        } else if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            if (obj.has("item")) {
                appendIngredientToken(obj.get("item").getAsString(), list);
            } else if (obj.has("tag")) {
                appendIngredientToken("#" + obj.get("tag").getAsString(), list);
            }
        }
        return list;
    }

    private static void appendIngredientToken(String token, List<ItemStack> out) {
        if (token == null || token.isBlank()) {
            return;
        }
        String rawId = token.startsWith("#") ? token.substring(1) : token;
        Item item = resolveItemId(rawId);
        if (item != Items.AIR) {
            out.add(new ItemStack(item));
        }
    }

    private static Item resolveItemId(String idStr) {
        Identifier id = Identifier.tryParse(idStr);
        if (id == null) {
            return Items.AIR;
        }
        Item found = BuiltInRegistries.ITEM.getValue(id);
        return found != null ? found : Items.AIR;
    }

    private static List<List<ItemStack>> createEmptyGrid() {
        List<List<ItemStack>> grid = new ArrayList<>(9);
        for (int i = 0; i < 9; i++) {
            grid.add(List.of());
        }
        return grid;
    }
}
