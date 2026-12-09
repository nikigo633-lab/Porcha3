package me.corruption.item;

import me.corruption.Settings;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.BrewingRecipe;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Рецепты зельеварки и крафт очищенного блока. */
public final class Recipes {

    private final Plugin plugin;
    private final Items items;
    private final Settings s;
    private final NamespacedKey purifiedKey;
    private final List<NamespacedKey> mixKeys;
    private final List<NamespacedKey> armorKeys = new ArrayList<>();
    private final Map<NamespacedKey, CItem> armorResults = new HashMap<>();

    public Recipes(Plugin plugin, Items items, Settings s) {
        this.plugin = plugin;
        this.items = items;
        this.s = s;
        this.purifiedKey = new NamespacedKey(plugin, "purified_block");
        this.mixKeys = List.of(
                new NamespacedKey(plugin, "brew_cleansing"),
                new NamespacedKey(plugin, "brew_cleansing_splash"),
                new NamespacedKey(plugin, "brew_corruption"),
                new NamespacedKey(plugin, "brew_corruption_splash"));
    }

    public NamespacedKey purifiedKey() {
        return purifiedKey;
    }

    /** Предмет, который даёт рецепт очищенной брони, или null. */
    public CItem armorResult(NamespacedKey key) {
        return armorResults.get(key);
    }

    /** Все рецепты верстака (для книги рецептов). */
    public List<NamespacedKey> craftingKeys() {
        List<NamespacedKey> keys = new ArrayList<>(armorKeys);
        keys.add(purifiedKey);
        return keys;
    }

    public void register() {
        unregister();

        ItemStack awkwardExample = new ItemStack(Material.POTION);
        PotionMeta awkwardMeta = (PotionMeta) awkwardExample.getItemMeta();
        awkwardMeta.setBasePotionType(PotionType.AWKWARD);
        awkwardExample.setItemMeta(awkwardMeta);

        RecipeChoice awkward = RecipeChoice.predicateChoice(item -> {
            if (item == null || item.getType() != Material.POTION || items.identify(item) != null) {
                return false;
            }
            return item.getItemMeta() instanceof PotionMeta meta && meta.getBasePotionType() == PotionType.AWKWARD;
        }, awkwardExample);
        RecipeChoice cleansing = RecipeChoice.predicateChoice(item -> items.identify(item) == CItem.CLEANSING,
                items.create(CItem.CLEANSING, 1));
        RecipeChoice corruption = RecipeChoice.predicateChoice(item -> items.identify(item) == CItem.CORRUPTION,
                items.create(CItem.CORRUPTION, 1));

        addMix(mixKeys.get(0), CItem.CLEANSING, awkward, s.cleansingIngredient);
        addMix(mixKeys.get(1), CItem.CLEANSING_SPLASH, cleansing, s.splashIngredient);
        addMix(mixKeys.get(2), CItem.CORRUPTION, awkward, s.corruptionIngredient);
        addMix(mixKeys.get(3), CItem.CORRUPTION_SPLASH, corruption, s.splashIngredient);

        // P = зелье очищения (обычное или взрывное; точная проверка в PrepareItemCraftEvent)
        // C = голубой бетон, H = блок пчелиных сот
        ShapedRecipe recipe = new ShapedRecipe(purifiedKey, items.create(CItem.PURIFIED_BLOCK, 1));
        recipe.shape("PCP", "CHC", "PCP");
        recipe.setIngredient('P', new RecipeChoice.MaterialChoice(Material.POTION, Material.SPLASH_POTION));
        recipe.setIngredient('C', Material.LIGHT_BLUE_CONCRETE);
        recipe.setIngredient('H', Material.HONEYCOMB_BLOCK);
        Bukkit.addRecipe(recipe);

        // Очищенная броня: рецепт кожаной брони + очищенный блок в любой пустой клетке.
        registerArmor(CItem.PURIFIED_HELMET, "helmet", "LLL", "L L");
        registerArmor(CItem.PURIFIED_CHESTPLATE, "chestplate", "L L", "LLL", "LLL");
        registerArmor(CItem.PURIFIED_LEGGINGS, "leggings", "LLL", "L L", "L L");
        registerArmor(CItem.PURIFIED_BOOTS, "boots", "L L", "L L");

        List<NamespacedKey> keys = craftingKeys();
        Bukkit.getOnlinePlayers().forEach(p -> p.discoverRecipes(keys));
    }

    private void registerArmor(CItem result, String name, String... pattern) {
        int h = pattern.length;
        int w = pattern[0].length();
        Set<String> seen = new LinkedHashSet<>();
        // Все сдвиги узора по сетке 3×3 и все пустые клетки для очищенного блока.
        for (int oy = 0; oy + h <= 3; oy++) {
            for (int ox = 0; ox + w <= 3; ox++) {
                char[][] grid = new char[3][3];
                for (char[] row : grid) {
                    Arrays.fill(row, ' ');
                }
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        grid[oy + y][ox + x] = pattern[y].charAt(x);
                    }
                }
                for (int py = 0; py < 3; py++) {
                    for (int px = 0; px < 3; px++) {
                        if (grid[py][px] != ' ') {
                            continue;
                        }
                        grid[py][px] = 'P';
                        seen.add(String.join("/", shrink(grid)));
                        grid[py][px] = ' ';
                    }
                }
            }
        }
        int i = 0;
        ItemStack out = items.create(result, 1);
        for (String shape : seen) {
            NamespacedKey key = new NamespacedKey(plugin, "armor_" + name + "_" + (i++));
            ShapedRecipe recipe = new ShapedRecipe(key, out);
            recipe.shape(shape.split("/"));
            recipe.setIngredient('L', Material.LEATHER);
            recipe.setIngredient('P', Material.MUSHROOM_STEM);
            Bukkit.addRecipe(recipe);
            armorKeys.add(key);
            armorResults.put(key, result);
        }
    }

    /** Убирает пустые строки и столбцы по краям (как это делает сама игра). */
    private static List<String> shrink(char[][] grid) {
        int top = 0;
        int bottom = 2;
        int left = 0;
        int right = 2;
        while (top <= bottom && new String(grid[top]).isBlank()) {
            top++;
        }
        while (bottom >= top && new String(grid[bottom]).isBlank()) {
            bottom--;
        }
        while (left <= right && columnBlank(grid, left, top, bottom)) {
            left++;
        }
        while (right >= left && columnBlank(grid, right, top, bottom)) {
            right--;
        }
        List<String> rows = new ArrayList<>();
        for (int y = top; y <= bottom; y++) {
            rows.add(new String(grid[y], left, right - left + 1));
        }
        return rows;
    }

    private static boolean columnBlank(char[][] grid, int x, int top, int bottom) {
        for (int y = top; y <= bottom; y++) {
            if (grid[y][x] != ' ') {
                return false;
            }
        }
        return true;
    }

    private void addMix(NamespacedKey key, CItem result, RecipeChoice input, Material ingredient) {
        ItemStack out = items.create(result, 1);
        Bukkit.addRecipe(new BrewingRecipe(key, out, input, new RecipeChoice.MaterialChoice(ingredient)));
    }

    public void unregister() {
        for (NamespacedKey key : mixKeys) {
            Bukkit.removeRecipe(key);
        }
        Bukkit.removeRecipe(purifiedKey);
        for (NamespacedKey key : armorKeys) {
            Bukkit.removeRecipe(key);
        }
        armorKeys.clear();
        armorResults.clear();
    }
}
