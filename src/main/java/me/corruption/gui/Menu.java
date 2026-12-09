package me.corruption.gui;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import me.corruption.CorruptionPlugin;
import me.corruption.Settings;
import me.corruption.core.CorruptionManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Страница меню в виде сундука. Кнопки собираются функцией build,
 * после каждого нажатия страница перерисовывается.
 */
public final class Menu implements InventoryHolder {

    /** Кнопка: иконка и действие. */
    record Button(Supplier<ItemStack> icon, BiConsumer<Player, ClickType> action) {
    }

    private final MenuManager manager;
    private final Inventory inventory;
    private final Consumer<Menu> build;
    private final boolean live;
    private final Map<Integer, Button> buttons = new HashMap<>();

    Menu(MenuManager manager, String title, int rows, boolean live, Consumer<Menu> build) {
        this.manager = manager;
        this.inventory = Bukkit.createInventory(this, rows * 9, Settings.mm(title));
        this.build = build;
        this.live = live;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    boolean isLive() {
        return live;
    }

    CorruptionPlugin plugin() {
        return manager.plugin();
    }

    MenuManager manager() {
        return manager;
    }

    void render() {
        buttons.clear();
        build.accept(this);
        ItemStack filler = icon(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < inventory.getSize(); i++) {
            Button b = buttons.get(i);
            inventory.setItem(i, b == null ? filler : b.icon().get());
        }
    }

    void click(Player player, int slot, ClickType type) {
        Button b = buttons.get(slot);
        if (b == null) {
            return;
        }
        if (!player.hasPermission("corruption.admin")) {
            player.closeInventory();
            return;
        }
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.4f, 1.4f);
        b.action().accept(player, type);
        if (player.getOpenInventory().getTopInventory().getHolder(false) == this) {
            render();
        }
    }

    // ================================================================
    //  Конструктор кнопок
    // ================================================================

    void button(int slot, Supplier<ItemStack> icon, BiConsumer<Player, ClickType> action) {
        buttons.put(slot, new Button(icon, action));
    }

    /** Просто кнопка с действием. */
    void action(int slot, Material material, String name, List<String> lore, BiConsumer<Player, ClickType> action) {
        button(slot, () -> icon(material, name, lore), action);
    }

    /** Кнопка перехода на другую страницу. */
    void link(int slot, Material material, String name, List<String> lore, Supplier<Menu> target) {
        List<String> l = new ArrayList<>(lore);
        l.add("");
        l.add("<yellow>Нажмите, чтобы открыть");
        button(slot, () -> icon(material, name, l), (p, c) -> manager.open(p, target.get()));
    }

    void back(int slot, Supplier<Menu> target) {
        action(slot, Material.ARROW, "<white>← Назад", List.of(), (p, c) -> manager.open(p, target.get()));
    }

    /**
     * Число из config.yml: ЛКМ прибавляет шаг, ПКМ отнимает, с Shift — шаг ×10.
     */
    void number(int slot, Material material, String name, String path, double def, double step, double min,
                double max, boolean integer, String unit, List<String> description) {
        button(slot, () -> {
            double v = plugin().getConfig().getDouble(path, def);
            List<String> lore = new ArrayList<>(description);
            lore.add("");
            lore.add("<gray>Сейчас: <white>" + CorruptionManager.trim(v) + unit);
            lore.add("<dark_gray>ЛКМ <gray>+" + CorruptionManager.trim(step) + "  <dark_gray>ПКМ <gray>−"
                    + CorruptionManager.trim(step) + "  <dark_gray>Shift <gray>×10");
            lore.add("<dark_gray>" + path);
            return icon(material, name + ": <white>" + CorruptionManager.trim(v) + unit, lore);
        }, (p, click) -> {
            double v = plugin().getConfig().getDouble(path, def);
            double d = click.isShiftClick() ? step * 10 : step;
            if (click.isRightClick()) {
                v -= d;
            } else if (click.isLeftClick()) {
                v += d;
            } else {
                return;
            }
            v = Math.max(min, Math.min(max, Math.round(v * 1000.0) / 1000.0));
            plugin().setConfigValue(path, integer ? (Object) (int) Math.round(v) : (Object) v);
        });
    }

    /** Переключатель вкл/выкл. */
    void toggle(int slot, String name, String path, boolean def, List<String> description) {
        button(slot, () -> {
            boolean v = plugin().getConfig().getBoolean(path, def);
            List<String> lore = new ArrayList<>(description);
            lore.add("");
            lore.add("<gray>Сейчас: " + (v ? "<green>включено" : "<red>выключено"));
            lore.add("<dark_gray>Нажмите, чтобы переключить");
            lore.add("<dark_gray>" + path);
            return icon(v ? Material.LIME_DYE : Material.GRAY_DYE, name + ": " + (v ? "<green>вкл" : "<red>выкл"), lore);
        }, (p, click) -> plugin().setConfigValue(path, !plugin().getConfig().getBoolean(path, def)));
    }

    /** Выбор из нескольких строковых значений по кругу. */
    void cycle(int slot, Material material, String name, String path, String def, List<String> values,
               List<String> description) {
        button(slot, () -> {
            String v = plugin().getConfig().getString(path, def);
            List<String> lore = new ArrayList<>(description);
            lore.add("");
            for (String option : values) {
                lore.add((option.equalsIgnoreCase(v) ? "<green>▶ " : "<dark_gray>  ") + option);
            }
            lore.add("<dark_gray>Нажмите, чтобы сменить");
            return icon(material, name + ": <white>" + v, lore);
        }, (p, click) -> {
            String v = plugin().getConfig().getString(path, def);
            int i = 0;
            for (int j = 0; j < values.size(); j++) {
                if (values.get(j).equalsIgnoreCase(v)) {
                    i = j;
                }
            }
            int next = click.isRightClick() ? (i - 1 + values.size()) % values.size() : (i + 1) % values.size();
            plugin().setConfigValue(path, values.get(next));
        });
    }

    // ================================================================
    //  Иконки
    // ================================================================

    static ItemStack icon(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.customName(Settings.mm(name).decoration(TextDecoration.ITALIC, false));
        List<Component> lines = new ArrayList<>();
        for (String line : lore) {
            lines.add(Settings.mm(line.isEmpty() ? " " : line).decoration(TextDecoration.ITALIC, false));
        }
        meta.lore(lines);
        item.setItemMeta(meta);
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay()
                .addHiddenComponents(DataComponentTypes.ATTRIBUTE_MODIFIERS, DataComponentTypes.DYED_COLOR,
                        DataComponentTypes.POTION_CONTENTS)
                .build());
        return item;
    }

    static ItemStack decorate(ItemStack item, List<String> extraLore) {
        ItemStack copy = item.clone();
        ItemMeta meta = copy.getItemMeta();
        List<Component> lines = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
        for (String line : extraLore) {
            lines.add(Settings.mm(line.isEmpty() ? " " : line).decoration(TextDecoration.ITALIC, false));
        }
        meta.lore(lines);
        copy.setItemMeta(meta);
        return copy;
    }
}
