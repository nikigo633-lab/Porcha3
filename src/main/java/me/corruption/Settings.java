package me.corruption;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.EntityType;
import me.corruption.meteor.MeteorSettings;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

/** Все значения из config.yml в удобном виде. */
public final class Settings {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    public String world;
    public int centerX;
    public int centerZ;

    public double speed;
    public double verticalFactor;
    public int maxRadius;
    public int minY;
    public int maxY;
    public boolean pauseWhenEmpty;
    public double maxMsPerTick;
    public int absorbPerTick;
    public boolean loadChunks;
    public int maxLoadedChunks;
    public int chunkKeepSeconds;
    public final Set<Material> excluded = new HashSet<>();
    public final List<BlockData> visualData = new ArrayList<>();
    public int[] visualCumulative = new int[0];
    public int visualTotal;
    public boolean spreadEffects;
    public double effectsChance;
    public boolean blockVanillaSculk;

    public boolean epicenterProtect;
    public boolean shriekersCanSummon;
    public int epicenterProtectRadius;

    public boolean debuffsEnabled;
    public final List<PotionEffect> debuffEffects = new ArrayList<>();
    public boolean debuffActionbar;

    public boolean announceEnabled;
    public long milestoneStep;

    public String bossbarMode;

    public Material splashIngredient;
    public Material cleansingIngredient;
    public Color cleansingColor;
    public int immunitySeconds;
    public int cleansingSplashRadius;
    public String cleansingModel;
    public String cleansingSplashModel;
    public Material corruptionIngredient;
    public Color corruptionColor;
    public int corruptionDurationSeconds;
    public int poisonLevel;
    public int corruptionSplashRadius;
    public boolean surfaceOnly;
    public String corruptionModel;
    public String corruptionSplashModel;

    public int purifiedRadius;
    public String purifiedModel;

    public boolean mobsEnabled;
    public double mobDamagePerSecond;
    public final List<PotionEffect> mobEffects = new ArrayList<>();
    public boolean mobSpareTamed;
    public final Set<EntityType> mobIgnore = new HashSet<>();

    public Color armorColor;
    public double armorWearBlocksPerPoint;
    public int armorIdleWearSeconds;
    public double armorDamagePerSecond;
    public double armorEffectsFromShare;
    public final List<PotionEffect> armorPartialEffects = new ArrayList<>();
    public boolean armorParticles;
    public String armorModelHelmet;
    public String armorModelChestplate;
    public String armorModelLeggings;
    public String armorModelBoots;

    public final MeteorSettings meteors = new MeteorSettings();

    private ConfigurationSection messages;

    public void load(FileConfiguration c, Logger log) {
        world = c.getString("world", "world");
        centerX = c.getInt("center.x", 0);
        centerZ = c.getInt("center.z", 0);

        speed = Math.max(0, c.getDouble("spread.speed", 20));
        verticalFactor = clamp(c.getDouble("spread.vertical-factor", 0.1), 0, 1);
        maxRadius = Math.max(0, c.getInt("spread.max-radius", 0));
        minY = c.getInt("spread.min-y", -64);
        maxY = c.getInt("spread.max-y", 320);
        pauseWhenEmpty = c.getBoolean("spread.pause-when-empty", false);
        maxMsPerTick = Math.max(0.5, c.getDouble("spread.max-ms-per-tick", 4));
        absorbPerTick = Math.max(0, c.getInt("spread.absorb-per-tick", 150));
        loadChunks = c.getBoolean("spread.load-chunks", true);
        maxLoadedChunks = Math.max(1, c.getInt("spread.max-loaded-chunks", 36));
        chunkKeepSeconds = Math.max(5, c.getInt("spread.chunk-keep-seconds", 20));

        excluded.clear();
        for (String name : c.getStringList("spread.excluded-blocks")) {
            Material m = Material.matchMaterial(name);
            if (m == null) {
                log.warning("excluded-blocks: неизвестный блок " + name);
            } else {
                excluded.add(m);
            }
        }
        if (!c.getBoolean("spread.infect-water", true)) {
            excluded.add(Material.WATER);
            excluded.add(Material.BUBBLE_COLUMN);
        }

        visualData.clear();
        List<Integer> cumulative = new ArrayList<>();
        visualTotal = 0;
        ConfigurationSection visual = c.getConfigurationSection("spread.visual");
        if (visual != null) {
            for (String name : visual.getKeys(false)) {
                int weight = visual.getInt(name);
                Material m = Material.matchMaterial(name);
                if (m == null || !m.isBlock() || weight <= 0) {
                    continue;
                }
                visualData.add(Bukkit.createBlockData(m));
                visualTotal += weight;
                cumulative.add(visualTotal);
            }
        }
        if (visualData.isEmpty()) {
            visualData.add(Bukkit.createBlockData(Material.SCULK));
            visualTotal = 1;
            cumulative.add(1);
        }
        visualCumulative = cumulative.stream().mapToInt(Integer::intValue).toArray();

        spreadEffects = c.getBoolean("spread.effects", true);
        effectsChance = clamp(c.getDouble("spread.effects-chance", 0.15), 0, 1);
        blockVanillaSculk = c.getBoolean("spread.block-vanilla-sculk-spread", true);

        epicenterProtect = c.getBoolean("epicenter.protect", true);
        shriekersCanSummon = c.getBoolean("epicenter.shriekers-can-summon", false);
        epicenterProtectRadius = c.getInt("epicenter.protect-radius", 11);

        debuffsEnabled = c.getBoolean("debuffs.enabled", true);
        debuffEffects.clear();
        for (String line : c.getStringList("debuffs.effects")) {
            PotionEffect effect = parseEffect(line);
            if (effect == null) {
                log.warning("debuffs.effects: не удалось разобрать " + line);
            } else {
                debuffEffects.add(effect);
            }
        }
        debuffActionbar = c.getBoolean("debuffs.actionbar", true);

        announceEnabled = c.getBoolean("announce.enabled", true);
        milestoneStep = Math.max(0, c.getLong("announce.milestone-step", 25000));

        bossbarMode = c.getString("bossbar", "admins").toLowerCase();

        splashIngredient = material(c.getString("potions.splash-ingredient"), Material.GUNPOWDER);
        cleansingIngredient = material(c.getString("potions.cleansing.ingredient"), Material.AMETHYST_SHARD);
        cleansingColor = color(c.getString("potions.cleansing.color"), Color.fromRGB(0x7FE3FF));
        immunitySeconds = Math.max(0, c.getInt("potions.cleansing.immunity-seconds", 20));
        cleansingSplashRadius = Math.max(1, c.getInt("potions.cleansing.splash-radius", 4));
        cleansingModel = c.getString("potions.cleansing.model", "");
        cleansingSplashModel = c.getString("potions.cleansing.splash-model", "");
        corruptionIngredient = material(c.getString("potions.corruption.ingredient"), Material.SCULK);
        corruptionColor = color(c.getString("potions.corruption.color"), Color.fromRGB(0x0B4F4A));
        corruptionDurationSeconds = Math.max(1, c.getInt("potions.corruption.duration-seconds", 30));
        poisonLevel = Math.max(0, c.getInt("potions.corruption.poison-level", 0));
        corruptionSplashRadius = Math.max(1, c.getInt("potions.corruption.splash-radius", 3));
        surfaceOnly = c.getBoolean("potions.corruption.splash-surface-only", true);
        corruptionModel = c.getString("potions.corruption.model", "");
        corruptionSplashModel = c.getString("potions.corruption.splash-model", "");

        purifiedRadius = Math.max(0, c.getInt("purified-block.radius", 2));
        purifiedModel = c.getString("purified-block.model", "corruption:purified_block");

        mobsEnabled = c.getBoolean("debuffs.mobs.enabled", true);
        mobDamagePerSecond = Math.max(0, c.getDouble("debuffs.mobs.damage-per-second", 1.0));
        parseEffects(c.getStringList("debuffs.mobs.effects"), mobEffects, log, "debuffs.mobs.effects");
        mobSpareTamed = c.getBoolean("debuffs.mobs.spare-tamed", false);
        mobIgnore.clear();
        List<String> ignore = c.isList("debuffs.mobs.ignore") ? c.getStringList("debuffs.mobs.ignore")
                : List.of("WARDEN", "ARMOR_STAND");
        for (String name : ignore) {
            try {
                mobIgnore.add(EntityType.valueOf(name.trim().toUpperCase()));
            } catch (IllegalArgumentException ex) {
                log.warning("debuffs.mobs.ignore: неизвестный моб " + name);
            }
        }

        armorColor = color(c.getString("purified-armor.color"), Color.fromRGB(0x9FF3FF));
        armorWearBlocksPerPoint = Math.max(0, c.getDouble("purified-armor.wear-blocks-per-point", 2.0));
        armorIdleWearSeconds = Math.max(0, c.getInt("purified-armor.idle-wear-seconds", 10));
        armorDamagePerSecond = Math.max(0, c.getDouble("purified-armor.damage-per-second", 0.5));
        armorEffectsFromShare = clamp(c.getDouble("purified-armor.effects-from-share", 0.5), 0, 1);
        parseEffects(c.isList("purified-armor.partial-effects") ? c.getStringList("purified-armor.partial-effects")
                : List.of("darkness:0:60", "slowness:0:40"), armorPartialEffects, log, "purified-armor.partial-effects");
        armorParticles = c.getBoolean("purified-armor.particles", true);
        armorModelHelmet = c.getString("purified-armor.models.helmet", "");
        armorModelChestplate = c.getString("purified-armor.models.chestplate", "");
        armorModelLeggings = c.getString("purified-armor.models.leggings", "");
        armorModelBoots = c.getString("purified-armor.models.boots", "");

        meteors.load(c, log);

        messages = c.getConfigurationSection("messages");
    }

    /** Строка сообщения с подстановкой {ключ} -> значение. */
    public String raw(String key, Object... replacements) {
        String s = messages == null ? key : messages.getString(key, key);
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            s = s.replace("{" + replacements[i] + "}", String.valueOf(replacements[i + 1]));
        }
        return s;
    }

    public Component msg(String key, Object... replacements) {
        return MM.deserialize(raw(key, replacements));
    }

    public Component prefixed(String key, Object... replacements) {
        return MM.deserialize(raw("prefix") + raw(key, replacements));
    }

    /** Строки для описания предмета: разделитель |, без курсива. */
    public List<Component> lore(String key, Object... replacements) {
        List<Component> lines = new ArrayList<>();
        for (String line : raw(key, replacements).split("\\|")) {
            lines.add(MM.deserialize(line).decoration(TextDecoration.ITALIC, false));
        }
        return lines;
    }

    public Component itemName(String key) {
        return MM.deserialize(raw(key)).decoration(TextDecoration.ITALIC, false);
    }

    public static Component mm(String text) {
        return MM.deserialize(text);
    }

    private static PotionEffect parseEffect(String line) {
        String[] parts = line.split(":");
        if (parts.length < 3) {
            return null;
        }
        try {
            PotionEffectType type = RegistryAccess.registryAccess()
                    .getRegistry(RegistryKey.MOB_EFFECT)
                    .get(NamespacedKey.minecraft(parts[0].trim().toLowerCase()));
            if (type == null) {
                return null;
            }
            int amplifier = Integer.parseInt(parts[1].trim());
            int ticks = Integer.parseInt(parts[2].trim());
            return new PotionEffect(type, ticks, amplifier, true, false, true);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static void parseEffects(List<String> lines, List<PotionEffect> out, Logger log, String path) {
        out.clear();
        for (String line : lines) {
            PotionEffect effect = parseEffect(line);
            if (effect == null) {
                log.warning(path + ": не удалось разобрать " + line);
            } else {
                out.add(effect);
            }
        }
    }

    private static Material material(String name, Material fallback) {
        if (name == null) {
            return fallback;
        }
        Material m = Material.matchMaterial(name);
        return m == null ? fallback : m;
    }

    private static Color color(String hex, Color fallback) {
        if (hex == null) {
            return fallback;
        }
        try {
            return Color.fromRGB(Integer.parseInt(hex.replace("#", ""), 16));
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
