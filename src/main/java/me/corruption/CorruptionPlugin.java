package me.corruption;

import me.corruption.armor.PurifiedArmor;
import me.corruption.command.CorruptionCommand;
import me.corruption.gui.MenuManager;
import me.corruption.meteor.MeteorManager;
import me.corruption.core.ChunkLoader;
import me.corruption.core.CorruptionManager;
import me.corruption.data.Storage;
import me.corruption.item.Items;
import me.corruption.item.Recipes;
import me.corruption.listener.BlockListener;
import me.corruption.listener.MiscListener;
import me.corruption.listener.PotionListener;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class CorruptionPlugin extends JavaPlugin {

    private Settings settings;
    private World world;
    private Storage storage;
    private ChunkLoader loader;
    private CorruptionManager manager;
    private Items items;
    private Recipes recipes;
    private MeteorManager meteors;
    private PurifiedArmor armor;
    private MenuManager menus;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        settings = new Settings();
        settings.load(getConfig(), getLogger());

        world = Bukkit.getWorld(settings.world);
        if (world == null) {
            getLogger().severe("Мир '" + settings.world + "' не найден. Укажите правильный world в config.yml.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        storage = new Storage(this, world);
        loader = new ChunkLoader(this, world);
        manager = new CorruptionManager(this, settings, world, storage, loader);
        meteors = new MeteorManager(this, settings, world, manager, loader);
        armor = new PurifiedArmor(this);
        items = new Items(this, settings);
        recipes = new Recipes(this, items, settings);
        menus = new MenuManager(this);

        for (Chunk chunk : world.getLoadedChunks()) {
            storage.onLoad(chunk);
        }
        manager.loadState();
        meteors.load();
        recipes.register();

        Bukkit.getPluginManager().registerEvents(new BlockListener(this), this);
        Bukkit.getPluginManager().registerEvents(new PotionListener(this), this);
        Bukkit.getPluginManager().registerEvents(new MiscListener(this), this);
        Bukkit.getPluginManager().registerEvents(menus, this);

        PluginCommand command = getCommand("porcha");
        if (command != null) {
            CorruptionCommand executor = new CorruptionCommand(this);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        }

        manager.startTasks();
        meteors.startTasks();
        menus.startTasks();
        getLogger().info("Порча загружена. Управление: /porcha");
    }

    @Override
    public void onDisable() {
        if (menus != null) {
            menus.closeAll();
        }
        if (meteors != null) {
            meteors.shutdown();
        }
        if (manager != null) {
            manager.shutdown();
        }
        if (recipes != null) {
            recipes.unregister();
        }
    }

    /** Перечитать config.yml (мир и центр после первого запуска не меняются). */
    public void reloadSettings() {
        reloadConfig();
        settings.load(getConfig(), getLogger());
        recipes.register();
        meteors.reloadSettings();
    }

    /** Сохранить значение в config.yml (комментарии сохраняются). */
    public void setConfigValue(String path, Object value) {
        getConfig().set(path, value);
        saveConfig();
        settings.load(getConfig(), getLogger());
        if (meteors != null) {
            meteors.reloadSettings();
        }
    }

    public Settings settings() {
        return settings;
    }

    public World world() {
        return world;
    }

    public Storage storage() {
        return storage;
    }

    public CorruptionManager manager() {
        return manager;
    }

    public Items items() {
        return items;
    }

    public MeteorManager meteors() {
        return meteors;
    }

    public PurifiedArmor armor() {
        return armor;
    }

    public Recipes recipes() {
        return recipes;
    }

    public MenuManager menus() {
        return menus;
    }

    public NamespacedKey purifiedRecipeKey() {
        return recipes.purifiedKey();
    }
}
