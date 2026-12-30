package ru.friend.combatmarker;

import net.minecraft.client.Minecraft;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraftforge.registries.ForgeRegistries;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class RecipeAndNoteManager {
    public static class PinnedRecipe {
        public final String id;
        public final ResourceLocation resultItemId;
        public final int resultCount;
        public final List<ResourceLocation> grid9; // 9 слотов 3x3 (null если пусто)
        public final Map<ResourceLocation, Integer> requiredCounts; // Итоговые нужные ресурсы

        public PinnedRecipe(String id, ResourceLocation resultItemId, int resultCount,
                            List<ResourceLocation> grid9, Map<ResourceLocation, Integer> requiredCounts) {
            this.id = id;
            this.resultItemId = resultItemId;
            this.resultCount = resultCount;
            this.grid9 = grid9;
            this.requiredCounts = requiredCounts;
        }
    }

    public static final List<PinnedRecipe> PINNED_RECIPES = new ArrayList<>();
    public static String hudPinnedRecipeId = ""; // Какой рецепт закреплён поверх игрового экрана
    public static final List<String> NOTES = new ArrayList<>();

    private static final Path SAVE_PATH = Paths.get("config", "combatmarker_notes_recipes.txt");

    // Закрепить рецепт по ItemStack (ищет рецепт в RecipeManager клиента, идеально работает с JEI!)
    public static boolean pinRecipeForStack(ItemStack targetStack) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || targetStack.isEmpty()) return false;

        Item targetItem = targetStack.getItem();
        for (Recipe<?> recipe : mc.level.getRecipeManager().getRecipes()) {
            ItemStack out = recipe.getResultItem(mc.level.registryAccess());
            if (!out.isEmpty() && out.is(targetItem)) {
                return pinRecipe(recipe, out);
            }
        }
        return false;
    }

    public static boolean pinRecipe(Recipe<?> recipe, ItemStack resultStack) {
        ResourceLocation resId = ForgeRegistries.ITEMS.getKey(resultStack.getItem());
        if (resId == null) return false;

        List<ResourceLocation> grid = new ArrayList<>(Collections.nCopies(9, null));
        Map<ResourceLocation, Integer> counts = new LinkedHashMap<>();

        NonNullList<Ingredient> ingredients = recipe.getIngredients();
        int width = 3;
        int height = 3;
        if (recipe instanceof ShapedRecipe shaped) {
            width = shaped.getWidth();
            height = shaped.getHeight();
        }

        int idx = 0;
        for (int r = 0; r < height && r < 3; r++) {
            for (int c = 0; c < width && c < 3; c++) {
                if (idx >= ingredients.size()) break;
                Ingredient ing = ingredients.get(idx++);
                ItemStack[] matching = ing.getItems();
                if (matching.length > 0 && !matching[0].isEmpty()) {
                    ResourceLocation ingId = ForgeRegistries.ITEMS.getKey(matching[0].getItem());
                    if (ingId != null) {
                        grid.set(r * 3 + c, ingId);
                        counts.put(ingId, counts.getOrDefault(ingId, 0) + 1);
                    }
                }
            }
        }

        // Если рецепт бесформенный и > width*height
        while (idx < ingredients.size() && idx < 9) {
            Ingredient ing = ingredients.get(idx++);
            ItemStack[] matching = ing.getItems();
            if (matching.length > 0 && !matching[0].isEmpty()) {
                ResourceLocation ingId = ForgeRegistries.ITEMS.getKey(matching[0].getItem());
                if (ingId != null) {
                    for (int s = 0; s < 9; s++) {
                        if (grid.get(s) == null) {
                            grid.set(s, ingId);
                            break;
                        }
                    }
                    counts.put(ingId, counts.getOrDefault(ingId, 0) + 1);
                }
            }
        }

        if (counts.isEmpty()) return false;

        String id = UUID.randomUUID().toString();
        PINNED_RECIPES.add(0, new PinnedRecipe(id, resId, resultStack.getCount(), grid, counts));
        if (hudPinnedRecipeId.isEmpty()) {
            hudPinnedRecipeId = id;
        }
        save();
        return true;
    }

    public static void removeRecipe(String id) {
        PINNED_RECIPES.removeIf(r -> r.id.equals(id));
        if (hudPinnedRecipeId.equals(id)) {
            hudPinnedRecipeId = PINNED_RECIPES.isEmpty() ? "" : PINNED_RECIPES.get(0).id;
        }
        save();
    }

    public static void toggleHudPin(String id) {
        hudPinnedRecipeId = hudPinnedRecipeId.equals(id) ? "" : id;
        save();
    }

    public static PinnedRecipe getHudPinnedRecipe() {
        if (hudPinnedRecipeId.isEmpty()) return null;
        for (PinnedRecipe r : PINNED_RECIPES) {
            if (r.id.equals(hudPinnedRecipeId)) return r;
        }
        return null;
    }

    public static int countItemInInventory(Player player, ResourceLocation itemId) {
        if (player == null || itemId == null) return 0;
        Item target = ForgeRegistries.ITEMS.getValue(itemId);
        if (target == null || target == Items.AIR) return 0;
        int total = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack st = player.getInventory().getItem(i);
            if (!st.isEmpty() && st.is(target)) {
                total += st.getCount();
            }
        }
        return total;
    }

    public static void addNote(String text) {
        if (text == null || text.trim().isEmpty()) return;
        NOTES.add(0, text.trim().replace("|", "/"));
        save();
    }

    public static void removeNote(int index) {
        if (index >= 0 && index < NOTES.size()) {
            NOTES.remove(index);
            save();
        }
    }

    public static void save() {
        try {
            Files.createDirectories(SAVE_PATH.getParent());
            List<String> lines = new ArrayList<>();
            lines.add("HUD_RECIPE=" + hudPinnedRecipeId);
            for (String n : NOTES) {
                lines.add("NOTE|" + n);
            }
            for (PinnedRecipe r : PINNED_RECIPES) {
                List<String> gStr = new ArrayList<>();
                for (ResourceLocation rl : r.grid9) {
                    gStr.add(rl != null ? rl.toString() : "none");
                }
                lines.add("RECIPE|" + r.id + "|" + r.resultItemId.toString() + "|" + r.resultCount + "|" + String.join(",", gStr));
            }
            Files.write(SAVE_PATH, lines, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    public static void load() {
        PINNED_RECIPES.clear();
        NOTES.clear();
        hudPinnedRecipeId = "";
        if (!Files.exists(SAVE_PATH)) return;
        try {
            List<String> lines = Files.readAllLines(SAVE_PATH, StandardCharsets.UTF_8);
            for (String line : lines) {
                if (line.startsWith("HUD_RECIPE=")) {
                    hudPinnedRecipeId = line.substring(11).trim();
                } else if (line.startsWith("NOTE|")) {
                    NOTES.add(line.substring(5));
                } else if (line.startsWith("RECIPE|")) {
                    String[] p = line.split("\\|");
                    if (p.length >= 5) {
                        String id = p[1];
                        ResourceLocation resId = new ResourceLocation(p[2]);
                        int resCount = Integer.parseInt(p[3]);
                        String[] rawGrid = p[4].split(",");
                        List<ResourceLocation> grid = new ArrayList<>();
                        Map<ResourceLocation, Integer> counts = new LinkedHashMap<>();
                        for (int i = 0; i < 9; i++) {
                            if (i < rawGrid.length && !rawGrid[i].equals("none")) {
                                ResourceLocation ingId = new ResourceLocation(rawGrid[i]);
                                grid.add(ingId);
                                counts.put(ingId, counts.getOrDefault(ingId, 0) + 1);
                            } else {
                                grid.add(null);
                            }
                        }
                        PINNED_RECIPES.add(new PinnedRecipe(id, resId, resCount, grid, counts));
                    }
                }
            }
        } catch (Exception ignored) {}
    }
}
