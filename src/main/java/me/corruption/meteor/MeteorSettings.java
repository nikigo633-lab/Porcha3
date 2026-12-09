package me.corruption.meteor;

import me.corruption.util.Weighted;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/** Настройки метеоритного дождя из раздела meteors в config.yml. */
public final class MeteorSettings {

    /** Параметры одного размера метеорита. */
    public static final class Tier {
        public int diameterMin;
        public int diameterMax;
        public double craterRadiusMult;
        public double craterDepthMult;
        public double damage;
        public double dangerRadiusMult;
        public double shake;
        public double shakeRadius;
        public double shakeSeconds;
        public int debris;
        public int fireSeconds;
        public double oreDensity;
        public double sculkStart;
        public double sculkEnd;
        public double bookChance;
        public double crustChance;
        public Weighted<BlockData> base = new Weighted<>();
        public Weighted<BlockData> crust = new Weighted<>();
        public Weighted<BlockData> ores = new Weighted<>();
        public Weighted<BlockData> sculk = new Weighted<>();
    }

    /** Один этап дождя. */
    public static final class Stage {
        public double durationMinutes;
        public double intervalStart;
        public double intervalEnd;
        public double countStart;
        public double countEnd;
    }

    /** Книга-подсказка. */
    public record Book(String title, String author, String stage, List<String> pages) {
    }

    public boolean enabled;
    public double timeScale;
    public double intensity;
    public int firstDelaySeconds;
    public int maxFalling;
    public double fallSeconds;
    public int spawnHeight;
    public double slant;
    public boolean damage;
    public double damageMultiplier;
    public boolean destroyBlocks;
    public boolean fire;
    public boolean debris;
    public double debrisMultiplier;
    public boolean shake;
    public double shakeMultiplier;
    public double particlesMultiplier;
    public boolean dropContainerItems;
    public double booksChanceMultiplier;
    public boolean announceStages;
    public double blend;
    public double msPerTick;
    public float viewRange;

    public double weightNearPlayers;
    public double weightWholeMap;
    public double weightAroundCenter;
    public int centerRadius;
    public int nearPlayerMin;
    public int nearPlayerMax;
    public int mapMargin;

    public final Map<MeteorTier, Stage> stages = new EnumMap<>(MeteorTier.class);
    public final Map<MeteorTier, Tier> tiers = new EnumMap<>(MeteorTier.class);

    public int finalWarningSeconds;
    public double finalFallSeconds;
    public int finalDiameter;
    public int finalCraterRadius;
    public int finalCraterDepth;
    public double finalDamage;
    public double finalDangerRadius;
    public double finalShake;
    public int finalSculkCover;
    public int finalDebris;
    public int finalEpicenterDelay;
    public boolean finalFlash;
    public int finalShellThickness;
    public int finalCracks;

    public double craterFloorChance;
    public Weighted<BlockData> craterFloor = new Weighted<>();
    public double rimHeightMult;

    public final List<Book> books = new ArrayList<>();

    public void load(FileConfiguration root, Logger log) {
        ConfigurationSection c = root.getConfigurationSection("meteors");
        if (c == null) {
            c = root.createSection("meteors");
        }
        enabled = c.getBoolean("enabled", true);
        timeScale = clamp(c.getDouble("time-scale", 1), 0.05, 100);
        intensity = clamp(c.getDouble("intensity", 1), 0.1, 20);
        firstDelaySeconds = Math.max(0, c.getInt("first-delay-seconds", 10));
        maxFalling = Math.max(1, c.getInt("max-falling", 12));
        fallSeconds = clamp(c.getDouble("fall-seconds", 4), 1, 30);
        spawnHeight = Math.max(0, c.getInt("spawn-height-above-world", 30));
        slant = clamp(c.getDouble("slant", 0.45), 0, 2);
        damage = c.getBoolean("damage", true);
        damageMultiplier = clamp(c.getDouble("damage-multiplier", 1), 0, 100);
        destroyBlocks = c.getBoolean("destroy-blocks", true);
        fire = c.getBoolean("fire", true);
        debris = c.getBoolean("debris", true);
        debrisMultiplier = clamp(c.getDouble("debris-multiplier", 1), 0, 10);
        shake = c.getBoolean("shake", true);
        shakeMultiplier = clamp(c.getDouble("shake-multiplier", 1), 0, 10);
        particlesMultiplier = clamp(c.getDouble("particles-multiplier", 1), 0, 10);
        dropContainerItems = c.getBoolean("drop-container-items", true);
        booksChanceMultiplier = clamp(c.getDouble("books-chance-multiplier", 1), 0, 100);
        announceStages = c.getBoolean("announce-stages", true);
        blend = clamp(c.getDouble("blend", 0.6), 0, 1);
        msPerTick = clamp(c.getDouble("max-ms-per-tick", 15), 1, 45);
        viewRange = (float) clamp(c.getDouble("view-range", 8), 1, 32);

        weightNearPlayers = Math.max(0, c.getDouble("locations.near-players", 30));
        weightWholeMap = Math.max(0, c.getDouble("locations.whole-map", 10));
        weightAroundCenter = Math.max(0, c.getDouble("locations.around-center", 60));
        centerRadius = Math.max(0, c.getInt("locations.center-radius", 250));
        nearPlayerMin = Math.max(0, c.getInt("locations.near-player-min", 15));
        nearPlayerMax = Math.max(nearPlayerMin + 1, c.getInt("locations.near-player-max", 90));
        mapMargin = Math.max(0, c.getInt("locations.map-margin", 64));

        double[][] stageDefaults = {
                {45, 900, 300, 1, 1},
                {45, 360, 90, 1, 2},
                {40, 120, 20, 1, 4}};
        for (int i = 0; i < MeteorTier.STAGES.length; i++) {
            MeteorTier tier = MeteorTier.STAGES[i];
            String p = "stages." + tier.id + ".";
            double[] d = stageDefaults[i];
            Stage st = new Stage();
            st.durationMinutes = clamp(c.getDouble(p + "duration-minutes", d[0]), 0, 100000);
            st.intervalStart = clamp(c.getDouble(p + "interval-start", d[1]), 1, 100000);
            st.intervalEnd = clamp(c.getDouble(p + "interval-end", d[2]), 1, 100000);
            st.countStart = clamp(c.getDouble(p + "count-start", d[3]), 0, 100);
            st.countEnd = clamp(c.getDouble(p + "count-end", d[4]), 0, 100);
            stages.put(tier, st);
        }

        for (MeteorTier tier : MeteorTier.values()) {
            tiers.put(tier, loadTier(c.getConfigurationSection("tiers." + tier.id), tier, log));
        }

        finalWarningSeconds = Math.max(0, c.getInt("final.warning-seconds", 60));
        finalFallSeconds = clamp(c.getDouble("final.fall-seconds", 12), 2, 60);
        finalDiameter = (int) clamp(c.getInt("final.diameter", 40), 8, 80);
        finalCraterRadius = (int) clamp(c.getInt("final.crater-radius", 52), finalDiameter / 2 + 2, 120);
        finalCraterDepth = (int) clamp(c.getInt("final.crater-depth", 18), 2, 60);
        finalDamage = Math.max(0, c.getDouble("final.damage", 200));
        finalDangerRadius = clamp(c.getDouble("final.danger-radius", finalDiameter * 2.0), 0, finalDiameter * 2.0);
        finalShake = clamp(c.getDouble("final.shake", 20), 0, 60);
        finalSculkCover = (int) clamp(c.getInt("final.sculk-cover-radius", 100), 0, 200);
        finalDebris = Math.max(0, c.getInt("final.debris", 220));
        finalEpicenterDelay = Math.max(0, c.getInt("final.epicenter-delay-seconds", 8));
        finalFlash = c.getBoolean("final.flash", true);
        finalShellThickness = (int) clamp(c.getInt("final.shell-thickness", 4), 2, finalDiameter / 3);
        finalCracks = (int) clamp(c.getInt("final.cracks", 5), 0, 12);

        craterFloorChance = clamp(c.getDouble("crater-floor-chance", 0.55), 0, 1);
        craterFloor = blocks(c.getConfigurationSection("crater-floor"), log, "crater-floor");
        if (craterFloor.isEmpty()) {
            craterFloor.add(Bukkit.createBlockData(Material.BLACKSTONE), 1);
        }
        rimHeightMult = clamp(c.getDouble("rim-height-mult", 0.35), 0, 3);

        books.clear();
        for (Map<?, ?> map : root.getMapList("meteors.books")) {
            Object title = map.get("title");
            Object author = map.get("author");
            Object stage = map.get("stage");
            Object pages = map.get("pages");
            List<String> pageList = new ArrayList<>();
            if (pages instanceof List<?> list) {
                for (Object o : list) {
                    pageList.add(String.valueOf(o));
                }
            }
            if (title != null && !pageList.isEmpty()) {
                books.add(new Book(String.valueOf(title), author == null ? "???" : String.valueOf(author),
                        stage == null ? "any" : String.valueOf(stage).toLowerCase(), pageList));
            }
        }
    }

    private Tier loadTier(ConfigurationSection c, MeteorTier type, Logger log) {
        // Значения по умолчанию для каждого размера
        double[] d = switch (type) {
            //            dmin dmax crR  crD  dmg  dang shake shR  shS  debr fire ore   s0    s1    book crust
            case SMALL -> new double[]{2, 3, 1.5, 0.7, 24, 2, 2, 70, 1.5, 6, 20, 0.10, 0, 0.06, 0.08, 0.5};
            case MEDIUM -> new double[]{4, 6, 1.35, 0.6, 45, 2, 5, 130, 2.5, 16, 40, 0.14, 0.06, 0.3, 0.2, 0.55};
            case LARGE -> new double[]{7, 10, 1.2, 0.55, 90, 2, 9, 220, 4, 32, 60, 0.18, 0.3, 0.65, 0.4, 0.6};
            case FINAL -> new double[]{40, 40, 1.3, 0.45, 200, 2, 20, 2000, 8, 220, 90, 0, 1, 1, 0, 0};
        };
        Tier t = new Tier();
        if (c == null) {
            c = new org.bukkit.configuration.MemoryConfiguration();
        }
        t.diameterMin = (int) clamp(c.getInt("diameter-min", (int) d[0]), 1, 30);
        t.diameterMax = (int) clamp(c.getInt("diameter-max", (int) d[1]), t.diameterMin, 30);
        t.craterRadiusMult = clamp(c.getDouble("crater-radius-mult", d[2]), 0, 5);
        t.craterDepthMult = clamp(c.getDouble("crater-depth-mult", d[3]), 0, 3);
        t.damage = Math.max(0, c.getDouble("damage", d[4]));
        // Опасный радиус не больше двух диаметров метеорита.
        t.dangerRadiusMult = clamp(c.getDouble("danger-radius-mult", d[5]), 0, 2);
        t.shake = clamp(c.getDouble("shake", d[6]), 0, 60);
        t.shakeRadius = clamp(c.getDouble("shake-radius", d[7]), 0, 5000);
        t.shakeSeconds = clamp(c.getDouble("shake-seconds", d[8]), 0, 30);
        t.debris = Math.max(0, c.getInt("debris", (int) d[9]));
        t.fireSeconds = Math.max(0, c.getInt("fire-seconds", (int) d[10]));
        t.oreDensity = clamp(c.getDouble("ore-density", d[11]), 0, 1);
        t.sculkStart = clamp(c.getDouble("sculk-start", d[12]), 0, 1);
        t.sculkEnd = clamp(c.getDouble("sculk-end", d[13]), 0, 1);
        t.bookChance = clamp(c.getDouble("book-chance", d[14]), 0, 1);
        t.crustChance = clamp(c.getDouble("crust-chance", d[15]), 0, 1);
        String prefix = "tiers." + type.id + ".";
        t.base = blocks(c.getConfigurationSection("base"), log, prefix + "base");
        t.crust = blocks(c.getConfigurationSection("crust"), log, prefix + "crust");
        t.ores = blocks(c.getConfigurationSection("ores"), log, prefix + "ores");
        t.sculk = blocks(c.getConfigurationSection("sculk"), log, prefix + "sculk");
        if (t.base.isEmpty()) {
            t.base.add(Bukkit.createBlockData(Material.STONE), 1);
        }
        if (t.crust.isEmpty()) {
            t.crust = t.base;
        }
        if (t.sculk.isEmpty()) {
            t.sculk.add(Bukkit.createBlockData(Material.SCULK), 1);
        }
        return t;
    }

    private static Weighted<BlockData> blocks(ConfigurationSection section, Logger log, String path) {
        Weighted<BlockData> w = new Weighted<>();
        if (section == null) {
            return w;
        }
        for (String key : section.getKeys(false)) {
            Material m = Material.matchMaterial(key);
            if (m == null || !m.isBlock()) {
                log.warning("meteors." + path + ": неизвестный блок " + key);
                continue;
            }
            w.add(Bukkit.createBlockData(m), section.getDouble(key));
        }
        return w;
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
