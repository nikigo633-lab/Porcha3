package me.corruption.gui;

import me.corruption.CorruptionPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;

/** Открывает страницы меню и обрабатывает нажатия. */
public final class MenuManager implements Listener {

    private final CorruptionPlugin plugin;

    public MenuManager(CorruptionPlugin plugin) {
        this.plugin = plugin;
    }

    CorruptionPlugin plugin() {
        return plugin;
    }

    public void openMain(Player player) {
        open(player, Menus.main(this));
    }

    void open(Player player, Menu menu) {
        menu.render();
        player.openInventory(menu.getInventory());
    }

    /** Живые страницы (статус) обновляются раз в секунду. */
    public void startTasks() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu menu && menu.isLive()) {
                    menu.render();
                }
            }
        }, 20L, 20L);
    }

    public void closeAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu) {
                p.closeInventory();
            }
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder(false) instanceof Menu menu)) {
            return;
        }
        event.setCancelled(true);
        if (event.getClickedInventory() != top || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        menu.click(player, event.getSlot(), event.getClick());
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof Menu) {
            event.setCancelled(true);
        }
    }
}
