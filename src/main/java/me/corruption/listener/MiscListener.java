package me.corruption.listener;

import me.corruption.CorruptionPlugin;
import me.corruption.data.Storage;
import me.corruption.item.CItem;
import me.corruption.item.Items;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.block.CauldronLevelChangeEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.EventPriority;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.BrewerInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;

import java.util.List;

/** Чанки, вход игроков, крафт очищенного блока и защита варки. */
public final class MiscListener implements Listener {

    private final CorruptionPlugin plugin;
    private final Storage storage;
    private final Items items;

    public MiscListener(CorruptionPlugin plugin) {
        this.plugin = plugin;
        this.storage = plugin.storage();
        this.items = plugin.items();
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        if (event.getWorld().equals(plugin.world())) {
            storage.onLoad(event.getChunk());
        }
    }

    @EventHandler
    public void onChunkUnload(ChunkUnloadEvent event) {
        if (event.getWorld().equals(plugin.world())) {
            storage.onUnload(event.getChunk());
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        event.getPlayer().discoverRecipes(plugin.recipes().craftingKeys());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        plugin.armor().forget(event.getPlayer());
    }

    /**
     * Проверка рецептов: в углах очищенного блока — именно зелья очищения,
     * в броне — именно очищенный блок. Очищенную броню нельзя перекрашивать и чинить на верстаке.
     */
    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        Recipe recipe = event.getRecipe();
        ItemStack[] matrix = event.getInventory().getMatrix();
        NamespacedKey key = recipe instanceof Keyed keyed ? keyed.getKey() : null;
        CItem armorResult = key == null ? null : plugin.recipes().armorResult(key);
        if (armorResult != null) {
            boolean ok = false;
            for (ItemStack item : matrix) {
                if (item != null && item.getType() == Material.MUSHROOM_STEM) {
                    ok = items.identify(item) == CItem.PURIFIED_BLOCK;
                    break;
                }
            }
            if (!ok) {
                event.getInventory().setResult(null);
            }
            return;
        }
        for (ItemStack item : matrix) {
            CItem type = items.identify(item);
            if (type != null && type.isArmor()) {
                event.getInventory().setResult(null);
                return;
            }
        }
        if (key == null || !key.equals(plugin.purifiedRecipeKey())) {
            return;
        }
        if (matrix.length < 9) {
            event.getInventory().setResult(null);
            return;
        }
        for (int slot : new int[]{0, 2, 6, 8}) {
            CItem type = items.identify(matrix[slot]);
            if (type != CItem.CLEANSING && type != CItem.CLEANSING_SPLASH) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    /** Очищенную броню нельзя отмыть в котле. */
    @EventHandler(ignoreCancelled = true)
    public void onCauldron(CauldronLevelChangeEvent event) {
        if (event.getReason() != CauldronLevelChangeEvent.ChangeReason.ARMOR_WASH
                || !(event.getEntity() instanceof Player player)) {
            return;
        }
        for (ItemStack item : new ItemStack[]{player.getInventory().getItemInMainHand(),
                player.getInventory().getItemInOffHand()}) {
            CItem type = items.identify(item);
            if (type != null && type.isArmor()) {
                event.setCancelled(true);
                return;
            }
        }
    }

    /** Обломок скалка от последнего метеорита приземлился: он становится «статичной» порчей. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDebrisLand(EntityChangeBlockEvent event) {
        if (!(event.getEntity() instanceof FallingBlock fb)
                || !fb.getPersistentDataContainer().has(plugin.meteors().debrisKey())) {
            return;
        }
        Block block = event.getBlock();
        if (!block.getWorld().equals(plugin.world())) {
            return;
        }
        // Что было на месте приземления (воздух, трава, вода) — вернётся при очищении.
        String saved = block.getBlockData().getAsString();
        Material expected = event.getBlockData().getMaterial();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (block.getType() == expected) {
                plugin.manager().registerStatic(block.getX(), block.getY(), block.getZ(), saved);
            }
        });
    }

    /**
     * Следит, чтобы ванильная варка не портила зелья плагина
     * (например, драконье дыхание или ферментированный глаз).
     */
    @EventHandler
    public void onBrew(BrewEvent event) {
        BrewerInventory inv = event.getContents();
        ItemStack ingredient = inv.getIngredient();
        Material ingredientType = ingredient == null ? Material.AIR : ingredient.getType();
        List<ItemStack> results = event.getResults();
        for (int i = 0; i < Math.min(3, results.size()); i++) {
            ItemStack input = inv.getItem(i);
            CItem in = items.identify(input);
            if (in == null) {
                continue;
            }
            CItem expected = null;
            if (ingredientType == plugin.settings().splashIngredient) {
                if (in == CItem.CLEANSING) {
                    expected = CItem.CLEANSING_SPLASH;
                } else if (in == CItem.CORRUPTION) {
                    expected = CItem.CORRUPTION_SPLASH;
                }
            }
            if (expected != null) {
                if (items.identify(results.get(i)) != expected) {
                    results.set(i, items.create(expected, 1));
                }
            } else {
                results.set(i, input.clone());
            }
        }
    }
}
