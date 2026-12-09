package me.corruption.item;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import me.corruption.Settings;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/** Создание и распознавание предметов плагина. Предмет узнаётся по метке в его данных. */
public final class Items {

    private final NamespacedKey key;
    private final Settings settings;

    public Items(Plugin plugin, Settings settings) {
        this.key = new NamespacedKey(plugin, "item");
        this.settings = settings;
    }

    public ItemStack create(CItem type, int amount) {
        ItemStack item = switch (type) {
            case CLEANSING -> potion(Material.POTION, settings.cleansingColor, settings.cleansingModel,
                    "item-cleansing-name", "item-cleansing-lore", 0);
            case CLEANSING_SPLASH -> potion(Material.SPLASH_POTION, settings.cleansingColor,
                    settings.cleansingSplashModel, "item-cleansing-splash-name", "item-cleansing-splash-lore",
                    settings.cleansingSplashRadius);
            case CORRUPTION -> potion(Material.POTION, settings.corruptionColor, settings.corruptionModel,
                    "item-corruption-name", "item-corruption-lore", 0);
            case CORRUPTION_SPLASH -> potion(Material.SPLASH_POTION, settings.corruptionColor,
                    settings.corruptionSplashModel, "item-corruption-splash-name", "item-corruption-splash-lore",
                    settings.corruptionSplashRadius);
            case PURIFIED_BLOCK -> purifiedBlock();
            case PURIFIED_HELMET -> armor(Material.LEATHER_HELMET, "item-armor-helmet-name", settings.armorModelHelmet);
            case PURIFIED_CHESTPLATE -> armor(Material.LEATHER_CHESTPLATE, "item-armor-chestplate-name",
                    settings.armorModelChestplate);
            case PURIFIED_LEGGINGS -> armor(Material.LEATHER_LEGGINGS, "item-armor-leggings-name",
                    settings.armorModelLeggings);
            case PURIFIED_BOOTS -> armor(Material.LEATHER_BOOTS, "item-armor-boots-name", settings.armorModelBoots);
        };
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, type.id);
        item.setItemMeta(meta);
        item.setAmount(Math.max(1, amount));
        return item;
    }

    public CItem identify(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        String id = item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        return id == null ? null : CItem.byId(id);
    }

    private ItemStack potion(Material material, Color color, String model, String nameKey, String loreKey,
                             int radius) {
        ItemStack item = new ItemStack(material);
        PotionMeta meta = (PotionMeta) item.getItemMeta();
        meta.setColor(color);
        meta.customName(settings.itemName(nameKey));
        meta.lore(settings.lore(loreKey, "radius", radius));
        applyModel(meta, model);
        item.setItemMeta(meta);
        // Ванильный список эффектов скрыт: эффекты накладывает плагин.
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay()
                .addHiddenComponents(DataComponentTypes.POTION_CONTENTS)
                .build());
        return item;
    }

    private ItemStack purifiedBlock() {
        ItemStack item = new ItemStack(Material.MUSHROOM_STEM);
        ItemMeta meta = item.getItemMeta();
        meta.customName(settings.itemName("item-purified-name"));
        meta.lore(settings.lore("item-purified-lore", "radius", settings.purifiedRadius));
        applyModel(meta, settings.purifiedModel);
        item.setItemMeta(meta);
        return item;
    }

    /** Кожаная броня уникального цвета. Прочность как у обычной кожаной. */
    private ItemStack armor(Material material, String nameKey, String model) {
        ItemStack item = new ItemStack(material);
        LeatherArmorMeta meta = (LeatherArmorMeta) item.getItemMeta();
        meta.setColor(settings.armorColor);
        meta.customName(settings.itemName(nameKey));
        meta.lore(settings.lore("item-armor-lore"));
        applyModel(meta, model);
        item.setItemMeta(meta);
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay()
                .addHiddenComponents(DataComponentTypes.DYED_COLOR)
                .build());
        return item;
    }

    private static void applyModel(ItemMeta meta, String model) {
        if (model == null || model.isBlank()) {
            return;
        }
        NamespacedKey modelKey = NamespacedKey.fromString(model);
        if (modelKey != null) {
            meta.setItemModel(modelKey);
        }
    }
}
