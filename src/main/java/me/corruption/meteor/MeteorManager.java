package me.corruption.meteor;

import me.corruption.CorruptionPlugin;
import me.corruption.Settings;
import me.corruption.core.ChunkLoader;
import me.corruption.core.CorruptionManager;
import me.corruption.util.BlockJob;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.logging.Level;

/**
 * Метеоритный дождь: расписание этапов, выбор мест, запуск метеоритов,
 * общий огонь и обломки, сохранение состояния. В конце — последний огромный метеорит.
 */
public final class MeteorManager {

    /** Состояние дождя. */
    public enum Phase { IDLE, RUNNING, PAUSED, FINAL, DONE }

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final CorruptionPlugin plugin;
    private final Settings s;
    private final World world;
    private final CorruptionManager corruption;
    private final ChunkLoader loader;
    private final Random rnd = new Random();
    private final BlockJob job;
    private final CameraShake shake;
    private final NamespacedKey debrisKey;
    private Terrain terrain;

    private final List<Meteor> falling = new ArrayList<>();
    private final List<Burning> burning = new ArrayList<>();
    private final List<BukkitTask> tasks = new ArrayList<>();
    private FinalMeteor finalMeteor;

    // --- сохраняемое состояние ---
    private Phase phase = Phase.IDLE;
    private int stage;
    private double stageElapsed;
    private double nextEventIn;
    private long totalFallen;
    private int saveCounter;

    private static final class Burning {
        Location center;
        double radius;
        int ticksLeft;
        double sculk;
        List<Block> fires;
    }

    public MeteorManager(CorruptionPlugin plugin, Settings s, World world, CorruptionManager corruption,
                         ChunkLoader loader) {
        this.plugin = plugin;
        this.s = s;
        this.world = world;
        this.corruption = corruption;
        this.loader = loader;
        this.job = new BlockJob(plugin, world, s.meteors.msPerTick);
        this.shake = new CameraShake(plugin);
        this.debrisKey = new NamespacedKey(plugin, "meteor_debris");
        this.terrain = new Terrain(world, corruption, s.meteors, rnd);
    }

    // ================================================================
    //  Доступ для метеоритов
    // ================================================================

    CorruptionPlugin plugin() {
        return plugin;
    }

    MeteorSettings ms() {
        return s.meteors;
    }

    Settings settings() {
        return s;
    }

    World world() {
        return world;
    }

    Random rnd() {
        return rnd;
    }

    BlockJob job() {
        return job;
    }

    public CameraShake shake() {
        return shake;
    }

    Terrain terrain() {
        return terrain;
    }

    ChunkLoader loader() {
        return loader;
    }

    CorruptionManager corruption() {
        return corruption;
    }

    public NamespacedKey debrisKey() {
        return debrisKey;
    }

    /** Частицы, видные издалека (до 512 блоков). */
    void particle(Particle particle, Location at, int count, double spread, double speed) {
        particle(particle, at, count, spread, speed, null);
    }

    <T> void particle(Particle particle, Location at, int count, double spread, double speed, T data) {
        if (count <= 0) {
            return;
        }
        world.spawnParticle(particle, at, Math.min(count, 600), spread, spread, spread, speed, data, true);
    }

    // ================================================================
    //  Задачи
    // ================================================================

    public void startTasks() {
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::secondTick, 20L, 20L));
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::burnTick, 4L, 4L));
    }

    public void reloadSettings() {
        terrain = new Terrain(world, corruption, s.meteors, rnd);
        job.setMsPerTick(s.meteors.msPerTick);
    }

    public void shutdown() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        for (Meteor m : falling) {
            m.cancel();
        }
        falling.clear();
        if (finalMeteor != null) {
            finalMeteor.abort();
        }
        job.flush();
        for (Burning b : burning) {
            extinguish(b);
        }
        burning.clear();
        shake.stopAll();
        save();
    }

    private void secondTick() {
        MeteorSettings ms = s.meteors;
        if (phase != Phase.RUNNING) {
            return;
        }
        if (++saveCounter >= 30) {
            saveCounter = 0;
            save();
        }
        MeteorSettings.Stage st = ms.stages.get(MeteorTier.STAGES[stage]);
        double dt = ms.timeScale;
        stageElapsed += dt;
        nextEventIn -= dt;
        double duration = st.durationMinutes * 60;
        if (stageElapsed >= duration) {
            nextStage(null);
            return;
        }
        if (nextEventIn <= 0) {
            double progress = duration <= 0 ? 1 : stageElapsed / duration;
            spawnEvent(progress);
            double interval = st.intervalStart + (st.intervalEnd - st.intervalStart) * progress;
            nextEventIn = interval * (0.75 + rnd.nextDouble() * 0.5);
        }
    }

    // ================================================================
    //  Управление
    // ================================================================

    public Phase phase() {
        return phase;
    }

    public boolean isActive() {
        return phase == Phase.RUNNING || phase == Phase.PAUSED || phase == Phase.FINAL;
    }

    public boolean isFinished() {
        return phase == Phase.DONE;
    }

    public MeteorTier currentStage() {
        return MeteorTier.STAGES[Math.max(0, Math.min(2, stage))];
    }

    public void startPhase(CommandSender sender) {
        if (phase == Phase.PAUSED) {
            resume(sender);
            return;
        }
        if (phase != Phase.IDLE) {
            reply(sender, "<yellow>Метеоритный дождь уже идёт.");
            return;
        }
        phase = Phase.RUNNING;
        stage = 0;
        stageElapsed = 0;
        nextEventIn = s.meteors.firstDelaySeconds;
        corruption.announceTitle(MM.deserialize(s.raw("meteor-start-title")), MM.deserialize(s.raw("meteor-start-subtitle")));
        corruption.announce(s.prefixed("meteor-start-chat"));
        for (Player p : world.getPlayers()) {
            p.playSound(p.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.8f, 0.5f);
        }
        reply(sender, "<green>Метеоритный дождь начался. Первый метеорит через "
                + CorruptionManager.formatTime(s.meteors.firstDelaySeconds) + ".");
        save();
    }

    public void pause(CommandSender sender) {
        if (phase != Phase.RUNNING) {
            reply(sender, "<yellow>Дождь сейчас не идёт.");
            return;
        }
        phase = Phase.PAUSED;
        reply(sender, "<green>Метеоритный дождь на паузе.");
        save();
    }

    public void resume(CommandSender sender) {
        if (phase != Phase.PAUSED) {
            reply(sender, "<yellow>Дождь не на паузе.");
            return;
        }
        phase = Phase.RUNNING;
        reply(sender, "<green>Метеоритный дождь продолжается.");
        save();
    }

    /** Перейти к следующему этапу (или к финалу). */
    public void nextStage(CommandSender sender) {
        if (phase != Phase.RUNNING && phase != Phase.PAUSED) {
            reply(sender, "<yellow>Дождь сейчас не идёт.");
            return;
        }
        if (stage >= MeteorTier.STAGES.length - 1) {
            startFinal(sender);
            return;
        }
        stage++;
        stageElapsed = 0;
        nextEventIn = Math.min(nextEventIn, 15);
        if (s.meteors.announceStages) {
            String key = stage == 1 ? "meteor-stage-medium" : "meteor-stage-large";
            corruption.announce(s.prefixed(key));
            for (Player p : world.getPlayers()) {
                p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 1f, 0.5f);
            }
        }
        reply(sender, "<green>Этап дождя: <white>" + currentStage().title);
        save();
    }

    /** Запустить последний метеорит. */
    public void startFinal(CommandSender sender) {
        if (phase == Phase.FINAL || phase == Phase.DONE) {
            reply(sender, "<yellow>Последний метеорит уже " + (phase == Phase.DONE ? "упал." : "летит."));
            return;
        }
        if (corruption.isInitialized() || corruption.isBuilding()) {
            reply(sender, "<red>Эпицентр уже существует. Сначала /porcha reset confirm.");
            return;
        }
        phase = Phase.FINAL;
        save();
        finalMeteor = new FinalMeteor(this, s.centerX, s.centerZ);
        finalMeteor.start(s.meteors.finalWarningSeconds);
        reply(sender, "<green>Последний метеорит запущен.");
    }

    /** Вызывается из FinalMeteor, когда кратер готов: пора создавать эпицентр. */
    void finalLanded() {
        phase = Phase.DONE;
        finalMeteor = null;
        save();
        corruption.awaken(null);
    }

    /** Сброс дождя (вместе с /porcha reset). */
    public void reset() {
        for (Meteor m : falling) {
            m.cancel();
        }
        falling.clear();
        if (finalMeteor != null) {
            finalMeteor.abort();
            finalMeteor = null;
        }
        phase = Phase.IDLE;
        stage = 0;
        stageElapsed = 0;
        nextEventIn = 0;
        totalFallen = 0;
        save();
    }

    /** Пропустить дождь: сразу считать его законченным (эпицентр создаётся обычным путём). */
    public void skip() {
        reset();
        phase = Phase.DONE;
        save();
    }

    // ================================================================
    //  Запуск метеоритов
    // ================================================================

    private void spawnEvent(double progress) {
        MeteorSettings ms = s.meteors;
        MeteorSettings.Stage st = ms.stages.get(currentStage());
        double count = (st.countStart + (st.countEnd - st.countStart) * progress) * ms.intensity;
        int n = (int) Math.floor(count);
        if (rnd.nextDouble() < count - n) {
            n++;
        }
        n = Math.max(1, n);
        for (int i = 0; i < n; i++) {
            MeteorTier tier = currentStage();
            // Плавный переход: в начале этапа часть метеоритов ещё прошлого размера.
            if (stage > 0 && rnd.nextDouble() < ms.blend * (1 - progress)) {
                tier = MeteorTier.STAGES[stage - 1];
            }
            MeteorTier chosen = tier;
            int delay = i == 0 ? 0 : rnd.nextInt(60) + 5;
            Bukkit.getScheduler().runTaskLater(plugin, () -> launch(chosen, null, false), delay);
        }
    }

    /** Общий прогресс дождя 0..1 (для количества скалка). */
    private double sculkFor(MeteorTier tier) {
        MeteorSettings.Tier t = s.meteors.tiers.get(tier);
        double progress;
        if (tier == MeteorTier.FINAL) {
            progress = 1;
        } else if (tier.ordinal() < stage) {
            progress = 1;
        } else if (tier.ordinal() > stage) {
            progress = 0;
        } else {
            MeteorSettings.Stage st = s.meteors.stages.get(tier);
            double duration = st.durationMinutes * 60;
            progress = duration <= 0 ? 1 : Math.min(1, stageElapsed / duration);
        }
        return t.sculkStart + (t.sculkEnd - t.sculkStart) * progress;
    }

    /**
     * Запустить один метеорит.
     * @param at точка падения или null (выбрать по правилам мест)
     * @param test тестовый запуск админом (без лимита)
     */
    public boolean launch(MeteorTier tier, Location at, boolean test) {
        if (tier == MeteorTier.FINAL) {
            return false;
        }
        falling.removeIf(Meteor::isDone);
        if (!test && falling.size() >= s.meteors.maxFalling) {
            return false;
        }
        int[] xz = at != null ? new int[]{at.getBlockX(), at.getBlockZ()} : pickLocation();
        if (xz == null) {
            return false;
        }
        MeteorSettings.Tier t = s.meteors.tiers.get(tier);
        boolean book = !s.meteors.books.isEmpty()
                && rnd.nextDouble() < t.bookChance * s.meteors.booksChanceMultiplier;
        Meteor meteor = new Meteor(this, tier, xz[0], xz[1], sculkFor(tier), book);
        falling.add(meteor);
        meteor.launch();
        totalFallen++;
        return true;
    }

    void meteorFinished(Meteor meteor) {
        falling.remove(meteor);
    }

    private int[] pickLocation() {
        MeteorSettings ms = s.meteors;
        WorldBorder border = world.getWorldBorder();
        List<Player> players = new ArrayList<>();
        for (Player p : world.getPlayers()) {
            if (p.getGameMode() != GameMode.SPECTATOR) {
                players.add(p);
            }
        }
        double wNear = players.isEmpty() ? 0 : ms.weightNearPlayers;
        double wMap = ms.weightWholeMap;
        double wCenter = ms.weightAroundCenter;
        if (wNear + wMap + wCenter <= 0) {
            wCenter = 1;
        }
        double total = wNear + wMap + wCenter;
        for (int attempt = 0; attempt < 20; attempt++) {
            double roll = rnd.nextDouble() * total;
            double x;
            double z;
            if (roll < wNear) {
                Location l = players.get(rnd.nextInt(players.size())).getLocation();
                double a = rnd.nextDouble() * Math.PI * 2;
                double dist = ms.nearPlayerMin + rnd.nextDouble() * (ms.nearPlayerMax - ms.nearPlayerMin);
                x = l.getX() + Math.cos(a) * dist;
                z = l.getZ() + Math.sin(a) * dist;
            } else if (roll < wNear + wMap) {
                double half = Math.max(0, Math.min(border.getSize() / 2 - ms.mapMargin, 29_000_000));
                Location c = border.getCenter();
                x = c.getX() + (rnd.nextDouble() * 2 - 1) * half;
                z = c.getZ() + (rnd.nextDouble() * 2 - 1) * half;
            } else {
                double a = rnd.nextDouble() * Math.PI * 2;
                double dist = Math.sqrt(rnd.nextDouble()) * ms.centerRadius;
                x = s.centerX + Math.cos(a) * dist;
                z = s.centerZ + Math.sin(a) * dist;
            }
            Location loc = new Location(world, x, 64, z);
            if (border.isInside(loc)) {
                return new int[]{(int) Math.floor(x), (int) Math.floor(z)};
            }
        }
        return null;
    }

    // ================================================================
    //  Обломки, огонь, книги
    // ================================================================

    /**
     * Разлетающиеся блоки. sculkInfection=true: приземлившись, блок станет «статичной» порчей
     * (её можно очистить, а живая порча её поглотит).
     */
    void spawnDebris(Location from, List<BlockData> samples, int count, double speed, boolean sculkInfection) {
        if (samples.isEmpty() || count <= 0) {
            return;
        }
        count = Math.min(count, 400);
        for (int i = 0; i < count; i++) {
            BlockData data = samples.get(rnd.nextInt(samples.size()));
            if (data.getMaterial().isAir() || !data.getMaterial().isSolid()) {
                continue;
            }
            Location at = from.clone().add((rnd.nextDouble() - 0.5) * 2, rnd.nextDouble() * 1.5, (rnd.nextDouble() - 0.5) * 2);
            FallingBlock fb = world.spawn(at, FallingBlock.class, f -> {
                f.setBlockData(data);
                f.setDropItem(false);
                f.setHurtEntities(false);
                if (sculkInfection) {
                    f.getPersistentDataContainer().set(debrisKey, PersistentDataType.BYTE, (byte) 1);
                }
            });
            double a = rnd.nextDouble() * Math.PI * 2;
            double h = (0.25 + rnd.nextDouble() * 0.6) * speed;
            double v = 0.45 + rnd.nextDouble() * 0.55 * Math.min(2.5, speed);
            fb.setVelocity(new Vector(Math.cos(a) * h, v, Math.sin(a) * h));
        }
    }

    void addBurning(Location center, double radius, int seconds, double sculk, List<Block> fires) {
        Burning b = new Burning();
        b.center = center.clone();
        b.radius = radius;
        b.ticksLeft = seconds * 20;
        b.sculk = sculk;
        b.fires = new ArrayList<>(fires);
        burning.add(b);
    }

    private void burnTick() {
        if (burning.isEmpty()) {
            return;
        }
        double pm = s.meteors.particlesMultiplier;
        Iterator<Burning> it = burning.iterator();
        while (it.hasNext()) {
            Burning b = it.next();
            b.ticksLeft -= 4;
            if (b.ticksLeft <= 0) {
                extinguish(b);
                it.remove();
                continue;
            }
            if (!world.isChunkLoaded(b.center.getBlockX() >> 4, b.center.getBlockZ() >> 4)) {
                continue;
            }
            double r = b.radius;
            int n = (int) Math.ceil((2 + r * 2) * pm);
            for (int i = 0; i < n; i++) {
                Location p = b.center.clone().add((rnd.nextDouble() - 0.5) * r * 2.2,
                        rnd.nextDouble() * r + 0.3, (rnd.nextDouble() - 0.5) * r * 2.2);
                world.spawnParticle(b.sculk > 0.5 && rnd.nextDouble() < b.sculk ? Particle.SOUL_FIRE_FLAME
                        : Particle.FLAME, p, 1, 0.15, 0.15, 0.15, 0.01);
            }
            world.spawnParticle(Particle.LARGE_SMOKE, b.center.clone().add(0, r, 0),
                    (int) Math.ceil(r * pm), r * 0.6, 0.3, r * 0.6, 0.02);
            if (rnd.nextInt(3) == 0) {
                world.spawnParticle(Particle.CAMPFIRE_SIGNAL_SMOKE, b.center.clone().add(0, r + 0.5, 0),
                        (int) Math.ceil(Math.max(1, r * 0.6) * pm), r * 0.3, 0.1, r * 0.3, 0.01, null, true);
            }
            if (rnd.nextInt(6) == 0) {
                world.spawnParticle(Particle.LAVA, b.center, (int) Math.ceil(r * pm), r * 0.5, r * 0.3, r * 0.5, 0);
                world.playSound(b.center, Sound.BLOCK_FIRE_AMBIENT, (float) Math.min(4, 1 + r * 0.5), 0.7f);
            }
        }
    }

    private void extinguish(Burning b) {
        for (Block fire : b.fires) {
            if (world.isChunkLoaded(fire.getX() >> 4, fire.getZ() >> 4) && fire.getType() == Material.FIRE) {
                fire.setType(Material.AIR, false);
            }
        }
    }

    void fillBookChest(Block block, MeteorTier tier) {
        ItemStack book = makeBook(tier);
        if (book == null || !(block.getState(false) instanceof Chest chest)) {
            return;
        }
        chest.getBlockInventory().addItem(book);
    }

    /** Случайная книга-подсказка для размера метеорита. */
    public ItemStack makeBook(MeteorTier tier) {
        List<MeteorSettings.Book> pool = new ArrayList<>();
        for (MeteorSettings.Book b : s.meteors.books) {
            if (b.stage().equals("any") || b.stage().equals(tier.id)) {
                pool.add(b);
            }
        }
        if (pool.isEmpty()) {
            pool.addAll(s.meteors.books);
        }
        if (pool.isEmpty()) {
            return null;
        }
        MeteorSettings.Book b = pool.get(rnd.nextInt(pool.size()));
        ItemStack item = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta = (BookMeta) item.getItemMeta();
        meta.title(Component.text(b.title()));
        meta.author(Component.text(b.author()));
        for (String page : b.pages()) {
            meta.addPages(MM.deserialize(page));
        }
        item.setItemMeta(meta);
        return item;
    }

    // ================================================================
    //  Объявления и статус
    // ================================================================

    void titleAll(Component title, Component subtitle, int fadeIn, int stay, int fadeOut) {
        Title t = Title.title(title, subtitle, Title.Times.times(Duration.ofMillis(fadeIn * 50L),
                Duration.ofMillis(stay * 50L), Duration.ofMillis(fadeOut * 50L)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showTitle(t);
        }
    }

    private void reply(CommandSender sender, String miniMessage) {
        if (sender != null) {
            sender.sendMessage(MM.deserialize(s.raw("prefix") + miniMessage));
        }
    }

    /** Текст для боссбара, пока порчи ещё нет. null — дождь не идёт. */
    public String bossbarState() {
        return switch (phase) {
            case RUNNING -> s.raw("state-meteors", "stage", currentStage().title,
                    "time", CorruptionManager.formatTime((long) Math.ceil(Math.max(0, nextEventIn) / s.meteors.timeScale)));
            case PAUSED -> s.raw("state-meteors-paused");
            case FINAL -> s.raw("state-meteors-final");
            default -> null;
        };
    }

    public List<String> statusLines() {
        List<String> lines = new ArrayList<>();
        String state = switch (phase) {
            case IDLE -> "<white>не начинался";
            case RUNNING -> "<gold>идёт";
            case PAUSED -> "<gray>на паузе";
            case FINAL -> "<red>падает последний метеорит";
            case DONE -> "<dark_aqua>закончился";
        };
        lines.add("<gray>Метеоритный дождь: " + state + (s.meteors.enabled ? "" : " <dark_gray>(выключен в конфиге)"));
        if (phase == Phase.RUNNING || phase == Phase.PAUSED) {
            MeteorSettings.Stage st = s.meteors.stages.get(currentStage());
            double duration = st.durationMinutes * 60;
            lines.add("<gray>Этап: <white>" + currentStage().title + " <dark_gray>(" + (stage + 1) + "/3)"
                    + " <gray>осталось <white>" + CorruptionManager.formatTime(
                    (long) Math.max(0, (duration - stageElapsed) / s.meteors.timeScale)));
            lines.add("<gray>Следующий метеорит через: <white>" + CorruptionManager.formatTime(
                    (long) Math.max(0, nextEventIn / s.meteors.timeScale)));
        }
        lines.add("<gray>Упало метеоритов: <white>" + totalFallen + " <dark_gray>| <gray>в воздухе: <white>"
                + falling.size() + " <dark_gray>| <gray>горят: <white>" + burning.size()
                + " <dark_gray>| <gray>ускорение: <white>x" + CorruptionManager.trim(s.meteors.timeScale));
        return lines;
    }

    public double stageElapsed() {
        return stageElapsed;
    }

    public double nextEventIn() {
        return nextEventIn;
    }

    public long totalFallen() {
        return totalFallen;
    }

    // ================================================================
    //  Сохранение
    // ================================================================

    public void load() {
        File file = new File(plugin.getDataFolder(), "meteors.yml");
        if (!file.exists()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        try {
            phase = Phase.valueOf(y.getString("phase", "IDLE"));
        } catch (IllegalArgumentException ex) {
            phase = Phase.IDLE;
        }
        stage = Math.max(0, Math.min(2, y.getInt("stage")));
        stageElapsed = y.getDouble("stage-elapsed");
        nextEventIn = y.getDouble("next-event-in");
        totalFallen = y.getLong("total-fallen");
        if (phase == Phase.FINAL) {
            // Сервер выключился во время финала: повторяем его с коротким предупреждением.
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                finalMeteor = new FinalMeteor(this, s.centerX, s.centerZ);
                finalMeteor.start(Math.min(15, s.meteors.finalWarningSeconds));
            }, 100L);
        }
    }

    public void save() {
        plugin.getDataFolder().mkdirs();
        YamlConfiguration y = new YamlConfiguration();
        y.set("phase", phase.name());
        y.set("stage", stage);
        y.set("stage-elapsed", stageElapsed);
        y.set("next-event-in", nextEventIn);
        y.set("total-fallen", totalFallen);
        try {
            y.save(new File(plugin.getDataFolder(), "meteors.yml"));
        } catch (IOException ex) {
            plugin.getLogger().log(Level.WARNING, "Не удалось сохранить meteors.yml", ex);
        }
    }

}
