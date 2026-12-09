package me.corruption.core;

import me.corruption.CorruptionPlugin;
import me.corruption.Settings;
import me.corruption.data.ChunkStore;
import me.corruption.armor.PurifiedArmor;
import me.corruption.data.Storage;
import me.corruption.meteor.MeteorManager;
import me.corruption.util.LongIndexSet;
import me.corruption.util.Pos;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Campfire;
import org.bukkit.block.Chest;
import org.bukkit.block.Jukebox;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.inventory.BlockInventoryHolder;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Сердце ивента: распространение, заражение, очистка, состояние. */
public final class CorruptionManager {

    public static final Set<Material> VISUAL = Set.of(
            Material.SCULK, Material.SCULK_CATALYST, Material.REINFORCED_DEEPSLATE,
            Material.SCULK_SHRIEKER, Material.SCULK_VEIN);

    private static final int[] COUNTDOWN = {3600, 1800, 900, 600, 300, 120, 60, 30, 10, 5, 4, 3, 2, 1};

    private final CorruptionPlugin plugin;
    private final Settings s;
    private final World world;
    private final Storage storage;
    private final ChunkLoader loader;
    private final LongIndexSet frontier = new LongIndexSet();
    private final Random rnd = new Random();
    private final BlockData purifiedData;

    // --- состояние ---
    private boolean initialized;
    private boolean active;
    private boolean building;
    private int epiX;
    private int epiY;
    private int epiZ;
    private long scheduledAt;
    private long scheduledTotal;
    private int lastCountdown = Integer.MAX_VALUE;
    private double surgeMult = 1;
    private long surgeUntil;
    private long totalInfected;
    private long totalAbsorbed;
    private long lastMilestone;
    private double budget;
    private final Map<UUID, Long> immunity = new HashMap<>();
    private final Set<UUID> bossbarHidden = new HashSet<>();
    private final BossBar bossBar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.PURPLE,
            BossBar.Overlay.PROGRESS);
    private final Set<UUID> bossbarViewers = new HashSet<>();
    private BukkitTask resetTask;
    private final List<BukkitTask> tasks = new ArrayList<>();

    public CorruptionManager(CorruptionPlugin plugin, Settings settings, World world, Storage storage,
                             ChunkLoader loader) {
        this.plugin = plugin;
        this.s = settings;
        this.world = world;
        this.storage = storage;
        this.loader = loader;
        this.purifiedData = Bukkit.createBlockData(
                "minecraft:mushroom_stem[up=true,down=true,north=false,east=false,south=false,west=false]");
    }

    // ================================================================
    //  Задачи
    // ================================================================

    public void startTasks() {
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L));
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::secondTick, 20L, 20L));
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, storage::flushDirty, 200L, 200L));
        tasks.add(Bukkit.getScheduler().runTaskTimer(plugin, this::saveState, 1200L, 1200L));
    }

    public void shutdown() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        if (resetTask != null) {
            resetTask.cancel();
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.hideBossBar(bossBar);
        }
        storage.flushDirty();
        saveState();
        loader.releaseAll();
    }

    private void tick() {
        if (!active || building || resetTask != null) {
            return;
        }
        if (s.pauseWhenEmpty && Bukkit.getOnlinePlayers().isEmpty()) {
            return;
        }
        if (frontier.size() == 0) {
            return;
        }
        double perTick = effectiveSpeed() / 20.0;
        budget = Math.min(budget + perTick, Math.max(1, perTick * 20));
        int toDo = (int) budget;
        // Поглощение «статичной» порчи (скалк метеорита, взрывные зелья) идёт отдельно и быстро:
        // такие блоки уже выглядят как порча, и тратить на них основную скорость незачем.
        int absorbCap = (int) Math.round(s.absorbPerTick * (surgeUntil > System.currentTimeMillis() ? surgeMult : 1));
        if (toDo <= 0 && absorbCap <= 0) {
            return;
        }
        long deadline = System.nanoTime() + (long) (s.maxMsPerTick * 1_000_000L);
        int maxAttempts = Math.max(0, toDo) * 6 + absorbCap * 3 + 16;
        int done = 0;
        int absorbed = 0;
        for (int a = 0; a < maxAttempts && (done < toDo || absorbed < absorbCap) && frontier.size() > 0; a++) {
            if ((a & 7) == 0 && System.nanoTime() > deadline) {
                break;
            }
            int result = spreadOnce(done < toDo, absorbed < absorbCap);
            if (result == SPREAD_NEW) {
                done++;
            } else if (result == SPREAD_ABSORBED) {
                absorbed++;
            }
        }
        budget -= done;
        totalAbsorbed += absorbed;
    }

    private void secondTick() {
        loader.tick();
        long now = System.currentTimeMillis();

        if (scheduledAt > 0 && !building) {
            long left = (scheduledAt - now + 999) / 1000;
            for (int threshold : COUNTDOWN) {
                if (left <= threshold && threshold < lastCountdown) {
                    lastCountdown = threshold;
                    if (left > threshold - 2) {
                        announce(s.prefixed("announce-countdown", "time", formatTime(threshold)));
                    }
                    break;
                }
            }
            if (now >= scheduledAt) {
                scheduledAt = 0;
                start(null);
            }
        }

        if (surgeUntil > 0 && now >= surgeUntil) {
            surgeUntil = 0;
            surgeMult = 1;
        }
        immunity.values().removeIf(until -> until < now);

        applyDebuffs(now);
        updateBossbar(now);
    }

    // ================================================================
    //  Распространение
    // ================================================================

    private static final int SPREAD_NONE = 0;
    private static final int SPREAD_NEW = 1;
    private static final int SPREAD_ABSORBED = 2;

    /**
     * Один шаг роста от случайного блока фронта.
     * @param allowNew    можно заражать новые блоки (есть бюджет скорости)
     * @param allowAbsorb можно поглощать «статичную» порчу (есть лимит поглощения)
     */
    private int spreadOnce(boolean allowNew, boolean allowAbsorb) {
        long p = frontier.random(rnd);
        int x = Pos.x(p);
        int y = Pos.y(p);
        int z = Pos.z(p);
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            requestChunk(x >> 4, z >> 4);
            return SPREAD_NONE;
        }
        if (!isSource(x, y, z)) {
            frontier.remove(p);
            return SPREAD_NONE;
        }

        boolean any = false;
        boolean pending = false;
        boolean[] ok = new boolean[6];
        for (int d = 0; d < 6; d++) {
            int nx = x + Pos.DIRS[d][0];
            int ny = y + Pos.DIRS[d][1];
            int nz = z + Pos.DIRS[d][2];
            if (ny < s.minY || ny > s.maxY || ny < world.getMinHeight() || ny >= world.getMaxHeight()) {
                continue;
            }
            if (!areaLoaded(nx, nz)) {
                pending = true;
                continue;
            }
            if (canInfect(nx, ny, nz, true)) {
                ok[d] = true;
                any = true;
            }
        }
        if (!any) {
            if (!pending) {
                frontier.remove(p);
            }
            return SPREAD_NONE;
        }

        // Направление выбирается с фиксированными весами, поэтому вертикаль всегда медленнее.
        double vertical = s.verticalFactor;
        double roll = rnd.nextDouble() * (4 + 2 * vertical);
        int dir;
        if (roll < 4) {
            dir = (int) roll;
        } else {
            dir = roll < 4 + vertical ? 4 : 5;
        }
        if (!ok[dir]) {
            return SPREAD_NONE;
        }
        int tx = x + Pos.DIRS[dir][0];
        int ty = y + Pos.DIRS[dir][1];
        int tz = z + Pos.DIRS[dir][2];
        ChunkStore target = storage.at(tx, tz);
        boolean absorb = target != null && target.raw(tx, ty, tz) != -1;
        if (absorb ? !allowAbsorb : !allowNew) {
            return SPREAD_NONE;
        }
        if (!infect(tx, ty, tz, false)) {
            return SPREAD_NONE;
        }
        if (absorb && s.spreadEffects && rnd.nextDouble() < s.effectsChance * 0.25) {
            world.spawnParticle(Particle.SCULK_CHARGE_POP, tx + 0.5, ty + 1.05, tz + 0.5, 2, 0.3, 0.05, 0.3, 0.01);
        }
        return absorb ? SPREAD_ABSORBED : SPREAD_NEW;
    }

    /** Загружены ли все чанки, нужные для проверки очищенных блоков вокруг (x, z). */
    private boolean areaLoaded(int x, int z) {
        int r = s.purifiedRadius;
        boolean all = true;
        for (int cx = (x - r) >> 4; cx <= (x + r) >> 4; cx++) {
            for (int cz = (z - r) >> 4; cz <= (z + r) >> 4; cz++) {
                if (!world.isChunkLoaded(cx, cz)) {
                    requestChunk(cx, cz);
                    all = false;
                }
            }
        }
        return all;
    }

    private void requestChunk(int cx, int cz) {
        if (s.loadChunks) {
            loader.request(cx, cz, s.maxLoadedChunks, s.chunkKeepSeconds * 1000L, false);
        }
    }

    /** Заражённый блок, от которого порча может идти дальше. */
    private boolean isSource(int x, int y, int z) {
        ChunkStore cs = storage.at(x, z);
        if (cs == null) {
            return false;
        }
        int raw = cs.raw(x, y, z);
        if (raw == -1) {
            return false;
        }
        int f = ChunkStore.flags(raw);
        if ((f & (ChunkStore.F_STATIC | ChunkStore.F_PURIFIED | ChunkStore.F_HOLE)) != 0) {
            return false;
        }
        Material m = world.getBlockAt(x, y, z).getType();
        if (VISUAL.contains(m)) {
            return true;
        }
        if ((f & ChunkStore.F_EPICENTER) != 0) {
            return !m.isAir();
        }
        // Блок заменили чем-то другим: запись устарела.
        cs.remove(x, y, z);
        totalInfected = Math.max(0, totalInfected - 1);
        return false;
    }

    /** Может ли блок быть заражён. spread=true: проверка для естественного распространения. */
    public boolean canInfect(int x, int y, int z, boolean spread) {
        if (y < s.minY || y > s.maxY || y < world.getMinHeight() || y >= world.getMaxHeight()) {
            return false;
        }
        if (spread && s.maxRadius > 0) {
            long dx = x - epiX;
            long dz = z - epiZ;
            if (dx * dx + dz * dz > (long) s.maxRadius * s.maxRadius) {
                return false;
            }
        }
        ChunkStore cs = storage.at(x, z);
        if (cs == null) {
            return false;
        }
        int raw = cs.raw(x, y, z);
        if (raw != -1) {
            int f = ChunkStore.flags(raw);
            // Живая порча поглощает «статичное» заражение от зелья.
            return spread && f == ChunkStore.F_STATIC;
        }
        if (isProtected(x, y, z)) {
            return false;
        }
        Material m = world.getBlockAt(x, y, z).getType();
        if (m.isAir() || s.excluded.contains(m)) {
            return false;
        }
        if (m.getHardness() < 0) {
            return false;
        }
        // Трава, вода, снег и т.п. становятся твёрдым скалком: не замуровываем в нём игрока.
        return m.isSolid() || !playerInside(x, y, z);
    }

    private boolean playerInside(int x, int y, int z) {
        for (Player p : world.getPlayers()) {
            Location l = p.getLocation();
            if (Math.abs(l.getX() - (x + 0.5)) < 1.0 && Math.abs(l.getZ() - (z + 0.5)) < 1.0
                    && l.getY() > y - 2 && l.getY() < y + 1) {
                return true;
            }
        }
        return false;
    }

    /** Защищён ли блок очищенным блоком поблизости. Незагруженный соседний чанк считается защитой. */
    public boolean isProtected(int x, int y, int z) {
        int r = s.purifiedRadius;
        for (int cx = (x - r) >> 4; cx <= (x + r) >> 4; cx++) {
            for (int cz = (z - r) >> 4; cz <= (z + r) >> 4; cz++) {
                ChunkStore cs = storage.get(cx, cz);
                if (cs == null) {
                    return true;
                }
                for (int local : cs.purifiedLocals()) {
                    int px = (cx << 4) + ChunkStore.localX(local);
                    int py = ChunkStore.localY(local);
                    int pz = (cz << 4) + ChunkStore.localZ(local);
                    if (Math.abs(px - x) <= r && Math.abs(py - y) <= r && Math.abs(pz - z) <= r) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Заразить блок. staticInfection=true: заражение не распространяется дальше. */
    public boolean infect(int x, int y, int z, boolean staticInfection) {
        ChunkStore cs = storage.at(x, z);
        if (cs == null) {
            return false;
        }
        long p = Pos.pack(x, y, z);
        int raw = cs.raw(x, y, z);
        if (raw != -1) {
            if (!staticInfection && ChunkStore.flags(raw) == ChunkStore.F_STATIC) {
                cs.setFlags(x, y, z, 0);
                frontier.add(p);
                return true;
            }
            return false;
        }
        Block block = world.getBlockAt(x, y, z);
        String original = block.getBlockData().getAsString();
        dropContents(block);
        block.setBlockData(pickVisual(), false);
        cs.put(x, y, z, original, staticInfection ? ChunkStore.F_STATIC : 0);
        storage.markHasData(x >> 4, z >> 4);
        if (!staticInfection) {
            frontier.add(p);
        }
        totalInfected++;
        checkMilestone();
        if (s.spreadEffects && rnd.nextDouble() < s.effectsChance) {
            Location loc = block.getLocation().add(0.5, 0.5, 0.5);
            world.spawnParticle(Particle.SCULK_CHARGE_POP, loc, 4, 0.35, 0.35, 0.35, 0.01);
            world.playSound(loc, Sound.BLOCK_SCULK_SPREAD, 0.7f, 0.8f + rnd.nextFloat() * 0.4f);
        }
        return true;
    }

    private BlockData pickVisual() {
        int roll = rnd.nextInt(s.visualTotal);
        for (int i = 0; i < s.visualCumulative.length; i++) {
            if (roll < s.visualCumulative[i]) {
                return s.visualData.get(i);
            }
        }
        return s.visualData.get(0);
    }

    /** Предметы из блоков с инвентарём просто выпадают. */
    public void dropContents(Block block) {
        BlockState state = block.getState();
        Location loc = block.getLocation().add(0.5, 0.5, 0.5);
        if (state instanceof Chest chest) {
            dropAndClear(chest.getBlockInventory(), loc);
        } else if (state instanceof BlockInventoryHolder holder) {
            dropAndClear(holder.getInventory(), loc);
        } else if (state instanceof Jukebox jukebox && jukebox.hasRecord()) {
            world.dropItemNaturally(loc, jukebox.getRecord());
        } else if (state instanceof Campfire campfire) {
            for (int i = 0; i < campfire.getSize(); i++) {
                ItemStack item = campfire.getItem(i);
                if (item != null && !item.getType().isAir()) {
                    world.dropItemNaturally(loc, item);
                }
            }
        }
    }

    private void dropAndClear(Inventory inventory, Location loc) {
        for (ItemStack item : inventory.getContents()) {
            if (item != null && !item.getType().isAir()) {
                world.dropItemNaturally(loc, item);
            }
        }
        inventory.clear();
    }

    /** Добавить во фронт заражённых соседей блока (после постройки или очистки рядом). */
    public void wakeNeighbors(int x, int y, int z) {
        if (!initialized) {
            return;
        }
        for (int[] d : Pos.DIRS) {
            int nx = x + d[0];
            int ny = y + d[1];
            int nz = z + d[2];
            if (world.isChunkLoaded(nx >> 4, nz >> 4) && isSource(nx, ny, nz)) {
                frontier.add(Pos.pack(nx, ny, nz));
            }
        }
    }

    private void wakeArea(int x, int y, int z, int r) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    int nx = x + dx;
                    int ny = y + dy;
                    int nz = z + dz;
                    if (world.isChunkLoaded(nx >> 4, nz >> 4) && isSource(nx, ny, nz)) {
                        frontier.add(Pos.pack(nx, ny, nz));
                    }
                }
            }
        }
    }

    // ================================================================
    //  Очистка и заражение зельями
    // ================================================================

    /**
     * Очистить порчу. cube=true: куб, иначе шар.
     * admin=true: очищает и эпицентр.
     */
    public int cleanse(Location center, int r, boolean cube, boolean admin, boolean effects) {
        int cx = center.getBlockX();
        int cy = center.getBlockY();
        int cz = center.getBlockZ();
        List<long[]> restored = new ArrayList<>();
        int r2 = r * r;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (!cube && dx * dx + dy * dy + dz * dz > r2) {
                        continue;
                    }
                    int x = cx + dx;
                    int y = cy + dy;
                    int z = cz + dz;
                    if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                        continue;
                    }
                    ChunkStore cs = storage.at(x, z);
                    int raw = cs == null ? -1 : cs.raw(x, y, z);
                    if (raw == -1) {
                        continue;
                    }
                    int f = ChunkStore.flags(raw);
                    if ((f & ChunkStore.F_PURIFIED) != 0) {
                        continue;
                    }
                    if (!admin && (f & (ChunkStore.F_EPICENTER | ChunkStore.F_HOLE)) != 0) {
                        continue;
                    }
                    restore(x, y, z, cs, raw);
                    restored.add(new long[]{x, y, z});
                }
            }
        }
        // Порча вокруг очищенного места снова пойдёт в наступление.
        for (long[] pos : restored) {
            wakeNeighbors((int) pos[0], (int) pos[1], (int) pos[2]);
        }
        if (effects) {
            Location loc = center.clone().add(0.5, 0.5, 0.5);
            world.spawnParticle(Particle.END_ROD, loc, 40, r * 0.4, r * 0.4, r * 0.4, 0.05);
            world.spawnParticle(Particle.WAX_OFF, loc, 30, r * 0.5, r * 0.5, r * 0.5, 0.5);
            world.playSound(loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.5f, 1.2f);
            world.playSound(loc, Sound.BLOCK_SCULK_BREAK, 1f, 0.6f);
            for (int i = 0; i < Math.min(20, restored.size()); i++) {
                long[] pos = restored.get(rnd.nextInt(restored.size()));
                world.spawnParticle(Particle.WAX_OFF, pos[0] + 0.5, pos[1] + 0.5, pos[2] + 0.5, 3,
                        0.3, 0.3, 0.3, 0.2);
            }
        }
        return restored.size();
    }

    private void restore(int x, int y, int z, ChunkStore cs, int raw) {
        int f = ChunkStore.flags(raw);
        Block block = world.getBlockAt(x, y, z);
        Material current = block.getType();
        boolean put = VISUAL.contains(current)
                || ((f & ChunkStore.F_HOLE) != 0 && current.isAir())
                || ((f & ChunkStore.F_EPICENTER) != 0);
        if (put) {
            try {
                block.setBlockData(Bukkit.createBlockData(cs.original(raw)), false);
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().fine("Не удалось восстановить блок " + cs.original(raw));
            }
        }
        cs.remove(x, y, z);
        frontier.remove(Pos.pack(x, y, z));
        if ((f & (ChunkStore.F_HOLE | ChunkStore.F_PURIFIED)) == 0) {
            totalInfected = Math.max(0, totalInfected - 1);
        }
    }

    /** Взрывное зелье порчи: статичное заражение без распространения. */
    public int splashInfect(Location center, int r) {
        int cx = center.getBlockX();
        int cy = center.getBlockY();
        int cz = center.getBlockZ();
        int count = 0;
        int r2 = r * r;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dy * dy + dz * dz > r2) {
                        continue;
                    }
                    int x = cx + dx;
                    int y = cy + dy;
                    int z = cz + dz;
                    if (!world.isChunkLoaded(x >> 4, z >> 4) || !canInfect(x, y, z, false)) {
                        continue;
                    }
                    if (s.surfaceOnly && !exposed(x, y, z)) {
                        continue;
                    }
                    if (infect(x, y, z, true)) {
                        count++;
                    }
                }
            }
        }
        Location loc = center.clone().add(0.5, 0.5, 0.5);
        world.spawnParticle(Particle.SCULK_SOUL, loc, 30, r * 0.4, r * 0.3, r * 0.4, 0.02);
        world.spawnParticle(Particle.SCULK_CHARGE_POP, loc, 40, r * 0.5, r * 0.3, r * 0.5, 0.02);
        world.playSound(loc, Sound.BLOCK_SCULK_CATALYST_BLOOM, 1.5f, 0.8f);
        return count;
    }

    /** Админская команда: живое заражение вокруг точки (новый очаг). */
    public int infectAround(Location center, int r) {
        int count = 0;
        int r2 = r * r;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dy * dy + dz * dz > r2) {
                        continue;
                    }
                    int x = center.getBlockX() + dx;
                    int y = center.getBlockY() + dy;
                    int z = center.getBlockZ() + dz;
                    if (world.isChunkLoaded(x >> 4, z >> 4) && canInfect(x, y, z, false)
                            && infect(x, y, z, false)) {
                        count++;
                    }
                }
            }
        }
        world.playSound(center, Sound.BLOCK_SCULK_CATALYST_BLOOM, 2f, 0.6f);
        return count;
    }

    private boolean exposed(int x, int y, int z) {
        for (int[] d : Pos.DIRS) {
            int nx = x + d[0];
            int nz = z + d[2];
            if (world.isChunkLoaded(nx >> 4, nz >> 4) && world.getBlockAt(nx, y + d[1], nz).getType().isAir()) {
                return true;
            }
        }
        return false;
    }

    // ================================================================
    //  Очищенный блок
    // ================================================================

    public BlockData purifiedData() {
        return purifiedData;
    }

    public boolean isPurified(Block block) {
        if (block.getType() != Material.MUSHROOM_STEM) {
            return false;
        }
        ChunkStore cs = storage.at(block.getX(), block.getZ());
        if (cs == null) {
            return false;
        }
        int raw = cs.raw(block.getX(), block.getY(), block.getZ());
        return raw != -1 && (ChunkStore.flags(raw) & ChunkStore.F_PURIFIED) != 0;
    }

    public void placePurified(Block block) {
        ChunkStore cs = storage.at(block.getX(), block.getZ());
        if (cs == null) {
            return;
        }
        block.setBlockData(purifiedData, false);
        cs.put(block.getX(), block.getY(), block.getZ(), "", ChunkStore.F_PURIFIED);
        storage.markHasData(block.getX() >> 4, block.getZ() >> 4);
        cleanse(block.getLocation(), s.purifiedRadius, true, false, false);
        Location loc = block.getLocation().add(0.5, 0.5, 0.5);
        world.spawnParticle(Particle.END_ROD, loc, 30, 1.2, 1.2, 1.2, 0.03);
        world.playSound(loc, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.6f);
    }

    public void removePurified(Block block) {
        ChunkStore cs = storage.at(block.getX(), block.getZ());
        if (cs == null) {
            return;
        }
        cs.remove(block.getX(), block.getY(), block.getZ());
        // Порча за границей защиты снова может идти внутрь.
        wakeArea(block.getX(), block.getY(), block.getZ(), s.purifiedRadius + 1);
        world.playSound(block.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 1f, 1.4f);
    }

    /** Ванилла меняет грани грибного блока при соседних изменениях: возвращаем нужное состояние. */
    public void fixPurified(Block block) {
        ChunkStore cs = storage.at(block.getX(), block.getZ());
        if (cs == null) {
            return;
        }
        int raw = cs.raw(block.getX(), block.getY(), block.getZ());
        if (raw == -1 || (ChunkStore.flags(raw) & ChunkStore.F_PURIFIED) == 0) {
            return;
        }
        if (block.getType() != Material.MUSHROOM_STEM) {
            cs.remove(block.getX(), block.getY(), block.getZ());
            return;
        }
        if (!block.getBlockData().matches(purifiedData)) {
            block.setBlockData(purifiedData, false);
        }
    }

    // ================================================================
    //  Эпицентр (используется EpicenterBuilder)
    // ================================================================

    void epicenterPlace(int x, int y, int z, BlockData data, boolean hole) {
        if (y < world.getMinHeight() || y >= world.getMaxHeight()) {
            return;
        }
        Block block = world.getBlockAt(x, y, z);
        Material current = block.getType();
        if (!current.isAir() && current.getHardness() < 0) {
            return; // бедрок и прочее не трогаем
        }
        if (hole && current.isAir()) {
            return;
        }
        ChunkStore cs = storage.at(x, z);
        if (cs == null) {
            return;
        }
        int raw = cs.raw(x, y, z);
        String original = raw != -1 ? cs.original(raw) : block.getBlockData().getAsString();
        dropContents(block);
        block.setBlockData(data, false);
        cs.put(x, y, z, original, ChunkStore.F_EPICENTER | (hole ? ChunkStore.F_HOLE : 0));
        storage.markHasData(x >> 4, z >> 4);
        if (!hole) {
            frontier.add(Pos.pack(x, y, z));
            if (raw == -1) {
                totalInfected++;
            }
        }
    }

    // ================================================================
    //  Метеориты
    // ================================================================

    /**
     * Метеорит хочет убрать блок. Эпицентр не трогаем, очищенный блок выпадает предметом,
     * запись о порче забывается.
     * @return false, если блок трогать нельзя
     */
    public boolean meteorClear(Block block) {
        ChunkStore cs = storage.at(block.getX(), block.getZ());
        if (cs == null) {
            return false;
        }
        int raw = cs.raw(block.getX(), block.getY(), block.getZ());
        if (raw == -1) {
            return true;
        }
        int f = ChunkStore.flags(raw);
        if ((f & (ChunkStore.F_EPICENTER | ChunkStore.F_HOLE)) != 0) {
            return false;
        }
        if ((f & ChunkStore.F_PURIFIED) != 0) {
            world.dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5),
                    plugin.items().create(me.corruption.item.CItem.PURIFIED_BLOCK, 1));
            cs.remove(block.getX(), block.getY(), block.getZ());
            block.setType(Material.AIR, false);
            return true;
        }
        forget(block);
        return true;
    }

    /**
     * Блок последнего метеорита: ставится как «статичная» порча. Исходный блок запоминается,
     * поэтому очищение возвращает то, что было до удара (обычно воздух).
     */
    public void meteorInfect(int x, int y, int z, BlockData data) {
        ChunkStore cs = storage.at(x, z);
        if (cs == null) {
            return;
        }
        Block block = world.getBlockAt(x, y, z);
        Material current = block.getType();
        if (!current.isAir() && current.getHardness() < 0) {
            return;
        }
        int raw = cs.raw(x, y, z);
        if (raw != -1) {
            int f = ChunkStore.flags(raw);
            if ((f & (ChunkStore.F_EPICENTER | ChunkStore.F_HOLE | ChunkStore.F_PURIFIED)) != 0) {
                return;
            }
            block.setBlockData(data, false);
            return;
        }
        String original = block.getBlockData().getAsString();
        dropContents(block);
        block.setBlockData(data, false);
        cs.put(x, y, z, original, ChunkStore.F_STATIC);
        storage.markHasData(x >> 4, z >> 4);
        totalInfected++;
    }

    /** Приземлившийся обломок скалка становится «статичной» порчей. */
    public void registerStatic(int x, int y, int z, String original) {
        ChunkStore cs = storage.at(x, z);
        if (cs == null || cs.raw(x, y, z) != -1) {
            return;
        }
        cs.put(x, y, z, original, ChunkStore.F_STATIC);
        storage.markHasData(x >> 4, z >> 4);
        totalInfected++;
    }

    public boolean inEpicenter(int x, int y, int z) {
        if (!initialized && !building) {
            return false;
        }
        int r = s.epicenterProtectRadius;
        return Math.abs(x - epiX) <= r && Math.abs(z - epiZ) <= r && y >= epiY - 12 && y <= epiY + 5;
    }

    public boolean isTracked(Block block) {
        ChunkStore cs = storage.at(block.getX(), block.getZ());
        return cs != null && cs.raw(block.getX(), block.getY(), block.getZ()) != -1;
    }

    /** Флаги блока или -1. */
    public int flagsAt(Block block) {
        ChunkStore cs = storage.at(block.getX(), block.getZ());
        if (cs == null) {
            return -1;
        }
        int raw = cs.raw(block.getX(), block.getY(), block.getZ());
        return raw == -1 ? -1 : ChunkStore.flags(raw);
    }

    /** Игрок сломал заражённый блок: просто забываем его. */
    public void forget(Block block) {
        ChunkStore cs = storage.at(block.getX(), block.getZ());
        if (cs == null) {
            return;
        }
        int raw = cs.raw(block.getX(), block.getY(), block.getZ());
        if (raw == -1) {
            return;
        }
        int f = ChunkStore.flags(raw);
        cs.remove(block.getX(), block.getY(), block.getZ());
        frontier.remove(Pos.pack(block.getX(), block.getY(), block.getZ()));
        if ((f & (ChunkStore.F_HOLE | ChunkStore.F_PURIFIED)) == 0) {
            totalInfected = Math.max(0, totalInfected - 1);
        }
    }

    // ================================================================
    //  Управление ивентом
    // ================================================================

    public void start(CommandSender sender) {
        if (resetTask != null) {
            reply(sender, "<red>Идёт сброс порчи, подождите.");
            return;
        }
        if (building) {
            reply(sender, "<yellow>Порча уже пробуждается.");
            return;
        }
        scheduledAt = 0;
        if (!initialized) {
            MeteorManager meteors = plugin.meteors();
            if (s.meteors.enabled && !meteors.isFinished()) {
                // Сначала метеоритный дождь, эпицентр появится после последнего метеорита.
                if (meteors.phase() == MeteorManager.Phase.FINAL) {
                    reply(sender, "<yellow>Последний метеорит уже летит.");
                } else {
                    meteors.startPhase(sender);
                }
                return;
            }
            awaken(sender);
            return;
        }
        if (active) {
            reply(sender, "<yellow>Порча уже активна.");
            return;
        }
        active = true;
        announce(s.prefixed("announce-resume"));
        reply(sender, "<green>Порча снова распространяется.");
        saveState();
    }

    /** Создать эпицентр с анимацией и запустить распространение. */
    public void awaken(CommandSender sender) {
        if (initialized || building) {
            reply(sender, "<yellow>Эпицентр уже создан.");
            return;
        }
        building = true;
        epiX = s.centerX;
        epiZ = s.centerZ;
        reply(sender, "<green>Запускаю пробуждение порчи в " + epiX + ", " + epiZ + "…");
        new EpicenterBuilder(plugin, this, s, world, loader).build(epiX, epiZ, y -> {
            epiY = y;
        }, () -> {
            building = false;
            initialized = true;
            active = true;
            saveState();
            reply(sender, "<green>Эпицентр создан, порча распространяется.");
        });
    }

    public void stop(CommandSender sender) {
        if (!initialized && plugin.meteors().phase() == MeteorManager.Phase.RUNNING) {
            plugin.meteors().pause(sender);
            return;
        }
        if (!active) {
            reply(sender, "<yellow>Порча и так не распространяется.");
            return;
        }
        active = false;
        announce(s.prefixed("announce-pause"));
        reply(sender, "<green>Порча остановлена.");
        saveState();
    }

    public void schedule(long seconds) {
        scheduledAt = System.currentTimeMillis() + seconds * 1000L;
        scheduledTotal = seconds * 1000L;
        lastCountdown = (int) Math.min(Integer.MAX_VALUE, seconds);
        announce(s.prefixed("announce-countdown", "time", formatTime(seconds)));
        saveState();
    }

    public void cancelSchedule() {
        scheduledAt = 0;
        saveState();
    }

    public void surge(double mult, long seconds) {
        surgeMult = Math.max(0.1, mult);
        surgeUntil = System.currentTimeMillis() + seconds * 1000L;
        announce(s.prefixed("announce-surge", "mult", trim(surgeMult)));
    }

    public double effectiveSpeed() {
        return s.speed * (surgeUntil > System.currentTimeMillis() ? surgeMult : 1);
    }

    public void reset(CommandSender sender) {
        if (resetTask != null) {
            reply(sender, "<yellow>Сброс уже идёт.");
            return;
        }
        if (building) {
            reply(sender, "<red>Дождитесь окончания пробуждения.");
            return;
        }
        active = false;
        scheduledAt = 0;
        plugin.meteors().reset();
        storage.flushDirty();
        Queue<Long> queue = new ArrayDeque<>(storage.chunksWithData());
        int totalChunks = queue.size();
        reply(sender, "<yellow>Сброс: восстанавливаю " + totalChunks + " чанков. Это может занять время.");
        resetTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            int processed = 0;
            while (processed < 2 && !queue.isEmpty()) {
                long k = queue.peek();
                int cx = Pos.chunkX(k);
                int cz = Pos.chunkZ(k);
                if (!world.isChunkLoaded(cx, cz)) {
                    loader.request(cx, cz, 0, 15000L, true);
                    return;
                }
                queue.poll();
                ChunkStore cs = storage.get(cx, cz);
                if (cs != null) {
                    cs.forEachCopy((local, raw) -> {
                        if ((ChunkStore.flags(raw) & ChunkStore.F_PURIFIED) != 0) {
                            return;
                        }
                        restore((cx << 4) + ChunkStore.localX(local), ChunkStore.localY(local),
                                (cz << 4) + ChunkStore.localZ(local), cs, raw);
                    });
                }
                processed++;
            }
            if (queue.isEmpty()) {
                resetTask.cancel();
                resetTask = null;
                frontier.clear();
                initialized = false;
                totalInfected = 0;
                lastMilestone = 0;
                storage.flushDirty();
                saveState();
                reply(sender, "<green>Сброс завершён. Мир восстановлен, порчу можно запускать заново.");
            }
        }, 1L, 1L);
    }

    public void grantImmunity(Player player) {
        if (s.immunitySeconds <= 0) {
            return;
        }
        immunity.put(player.getUniqueId(), System.currentTimeMillis() + s.immunitySeconds * 1000L);
        player.sendMessage(s.prefixed("immunity", "seconds", s.immunitySeconds));
    }

    public void toggleBossbar(Player player) {
        if (!bossbarHidden.remove(player.getUniqueId())) {
            bossbarHidden.add(player.getUniqueId());
        }
    }

    // ================================================================
    //  Дебаффы и боссбар
    // ================================================================

    private void applyDebuffs(long now) {
        PurifiedArmor armor = plugin.armor();
        for (Player p : world.getPlayers()) {
            GameMode gm = p.getGameMode();
            boolean survival = gm == GameMode.SURVIVAL || gm == GameMode.ADVENTURE;
            Location l = p.getLocation();
            int x = l.getBlockX();
            int y = l.getBlockY();
            int z = l.getBlockZ();
            boolean on = initialized && (onCorruption(x, y - 1, z) || onCorruption(x, y, z));
            int pieces = armor.pieces(p);
            armor.particles(p, pieces, on);
            if (!on || !survival || !s.debuffsEnabled || immunity.containsKey(p.getUniqueId())) {
                armor.offCorruption(p);
                continue;
            }
            double share = armor.applyCorruption(p);
            if (s.debuffActionbar) {
                if (share >= 1) {
                    p.sendActionBar(s.msg("actionbar-on-corruption"));
                } else if (share <= 0) {
                    p.sendActionBar(s.msg("actionbar-armor-full"));
                } else {
                    p.sendActionBar(s.msg("actionbar-armor-partial", "percent", (int) Math.round(share * 100)));
                }
            }
        }
        if (initialized && s.debuffsEnabled && s.mobsEnabled) {
            applyMobDebuffs();
        }
    }

    /** Мобы на порче получают урон и эффекты. */
    private void applyMobDebuffs() {
        DamageSource source = DamageSource.builder(DamageType.WITHER).build();
        for (LivingEntity e : world.getLivingEntities()) {
            if (e instanceof Player || e.isDead() || s.mobIgnore.contains(e.getType())) {
                continue;
            }
            if (s.mobSpareTamed && ((e instanceof Tameable tame && tame.isTamed()) || e.customName() != null)) {
                continue;
            }
            Location l = e.getLocation();
            int x = l.getBlockX();
            int y = l.getBlockY();
            int z = l.getBlockZ();
            if (!onCorruption(x, y - 1, z) && !onCorruption(x, y, z)) {
                continue;
            }
            double dmg = s.mobDamagePerSecond;
            int whole = (int) dmg;
            if (rnd.nextDouble() < dmg - whole) {
                whole++;
            }
            if (whole > 0) {
                e.damage(whole, source);
            }
            for (PotionEffect effect : s.mobEffects) {
                e.addPotionEffect(effect);
            }
        }
    }

    private boolean onCorruption(int x, int y, int z) {
        ChunkStore cs = storage.at(x, z);
        if (cs == null) {
            return false;
        }
        int raw = cs.raw(x, y, z);
        if (raw == -1 || (ChunkStore.flags(raw) & (ChunkStore.F_PURIFIED | ChunkStore.F_HOLE)) != 0) {
            return false;
        }
        return VISUAL.contains(world.getBlockAt(x, y, z).getType());
    }

    private void updateBossbar(long now) {
        String state;
        BossBar.Color color;
        float progress = 1f;
        if (building) {
            state = s.raw("state-building");
            color = BossBar.Color.RED;
        } else if (scheduledAt > 0) {
            long left = Math.max(0, (scheduledAt - now) / 1000);
            state = s.raw("state-scheduled", "time", formatTime(left));
            color = BossBar.Color.YELLOW;
            progress = scheduledTotal > 0 ? (float) Math.max(0, Math.min(1, (scheduledAt - now) / (double) scheduledTotal)) : 1f;
        } else if (!initialized && plugin.meteors().bossbarState() != null) {
            state = plugin.meteors().bossbarState();
            color = BossBar.Color.RED;
        } else if (!initialized) {
            state = s.raw("state-idle");
            color = BossBar.Color.WHITE;
        } else if (active) {
            state = s.raw("state-active");
            color = BossBar.Color.PURPLE;
        } else {
            state = s.raw("state-paused");
            color = BossBar.Color.WHITE;
        }
        bossBar.name(s.msg("bossbar", "state", state, "count", number(totalInfected),
                "speed", trim(effectiveSpeed())));
        bossBar.color(color);
        bossBar.progress(progress);

        Set<UUID> shouldSee = new HashSet<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean see = switch (s.bossbarMode) {
                case "all" -> !bossbarHidden.contains(p.getUniqueId());
                case "admins" -> p.hasPermission("corruption.admin") && !bossbarHidden.contains(p.getUniqueId());
                default -> false;
            };
            if (see) {
                shouldSee.add(p.getUniqueId());
                p.showBossBar(bossBar);
            } else if (bossbarViewers.contains(p.getUniqueId())) {
                p.hideBossBar(bossBar);
            }
        }
        bossbarViewers.clear();
        bossbarViewers.addAll(shouldSee);
    }

    private void checkMilestone() {
        if (s.milestoneStep <= 0 || totalInfected < lastMilestone + s.milestoneStep) {
            return;
        }
        lastMilestone = (totalInfected / s.milestoneStep) * s.milestoneStep;
        announce(s.prefixed("announce-milestone", "count", number(lastMilestone)));
    }

    // ================================================================
    //  Объявления
    // ================================================================

    public void announce(Component message) {
        if (s.announceEnabled) {
            Bukkit.broadcast(message);
        }
    }

    public void announceTitle(Component title, Component subtitle) {
        if (!s.announceEnabled) {
            return;
        }
        Title t = Title.title(title, subtitle,
                Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(4), Duration.ofSeconds(1)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showTitle(t);
        }
    }

    private void reply(CommandSender sender, String miniMessage) {
        if (sender != null) {
            sender.sendMessage(Settings.mm(s.raw("prefix") + miniMessage));
        }
    }

    // ================================================================
    //  Статус
    // ================================================================

    public List<String> statusLines() {
        List<String> lines = new ArrayList<>();
        String state = building ? "<red>пробуждение" : !initialized ? "<white>не запущена"
                : active ? "<light_purple>активна" : "<gray>на паузе";
        lines.add("<gray>Состояние: " + state);
        lines.add("<gray>Эпицентр: <white>" + (initialized ? epiX + " " + epiY + " " + epiZ
                : s.centerX + " ? " + s.centerZ + " (ещё не создан)"));
        lines.add("<gray>Заражено блоков: <white>" + number(totalInfected));
        lines.add("<gray>Активный фронт: <white>" + number(frontier.size()) + " <dark_gray>(блоки, от которых идёт рост)");
        lines.add("<gray>Поглощено статичной порчи: <white>" + number(totalAbsorbed)
                + " <dark_gray>(скалк метеорита и зелий, до " + number(s.absorbPerTick * 20L) + " бл/с)");
        lines.add("<gray>Скорость: <white>" + trim(s.speed) + " бл/с"
                + (surgeUntil > System.currentTimeMillis() ? " <red>(всплеск x" + trim(surgeMult) + ", ещё "
                + formatTime((surgeUntil - System.currentTimeMillis()) / 1000) + ")" : ""));
        lines.add("<gray>Вертикаль: <white>x" + trim(s.verticalFactor)
                + " <dark_gray>| <gray>Макс. радиус: <white>" + (s.maxRadius == 0 ? "без ограничений" : s.maxRadius));
        lines.add("<gray>Дебаффы: <white>" + (s.debuffsEnabled ? "вкл" : "выкл")
                + " <dark_gray>| <gray>Объявления: <white>" + (s.announceEnabled ? "вкл" : "выкл"));
        if (scheduledAt > 0) {
            lines.add("<gray>Старт через: <yellow>" + formatTime((scheduledAt - System.currentTimeMillis()) / 1000));
        }
        lines.add("<gray>Чанков с порчей: <white>" + storage.chunksWithData().size()
                + " <dark_gray>| <gray>Держу загруженными: <white>" + loader.held());
        return lines;
    }

    public boolean isInitialized() {
        return initialized;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isBuilding() {
        return building;
    }

    public Location epicenterLocation() {
        return new Location(world, epiX + 0.5, epiY + 2, epiZ + 0.5);
    }

    // ================================================================
    //  Сохранение
    // ================================================================

    public void loadState() {
        File file = new File(plugin.getDataFolder(), "state.yml");
        if (file.exists()) {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
            initialized = y.getBoolean("initialized");
            active = y.getBoolean("active");
            epiX = y.getInt("epicenter.x");
            epiY = y.getInt("epicenter.y");
            epiZ = y.getInt("epicenter.z");
            scheduledAt = y.getLong("scheduled-at");
            scheduledTotal = y.getLong("scheduled-total");
            totalInfected = y.getLong("total-infected");
            lastMilestone = y.getLong("last-milestone");
            for (String k : y.getStringList("chunks")) {
                try {
                    storage.chunksWithData().add(Long.parseLong(k));
                } catch (NumberFormatException ignored) {
                    // пропускаем
                }
            }
            for (String u : y.getStringList("bossbar-hidden")) {
                try {
                    bossbarHidden.add(UUID.fromString(u));
                } catch (IllegalArgumentException ignored) {
                    // пропускаем
                }
            }
            if (scheduledAt > 0 && scheduledAt < System.currentTimeMillis()) {
                scheduledAt = System.currentTimeMillis() + 5000; // старт был пропущен, пока сервер был выключен
            }
        }
        File front = new File(plugin.getDataFolder(), "frontier.bin");
        if (front.exists()) {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                    new GZIPInputStream(new FileInputStream(front))))) {
                int n = in.readInt();
                for (int i = 0; i < n; i++) {
                    frontier.add(in.readLong());
                }
            } catch (IOException ex) {
                plugin.getLogger().log(Level.WARNING, "Не удалось прочитать frontier.bin", ex);
            }
        }
    }

    public void saveState() {
        plugin.getDataFolder().mkdirs();
        YamlConfiguration y = new YamlConfiguration();
        y.set("initialized", initialized);
        y.set("active", active);
        y.set("epicenter.x", epiX);
        y.set("epicenter.y", epiY);
        y.set("epicenter.z", epiZ);
        y.set("scheduled-at", scheduledAt);
        y.set("scheduled-total", scheduledTotal);
        y.set("total-infected", totalInfected);
        y.set("last-milestone", lastMilestone);
        List<String> chunks = new ArrayList<>();
        for (long k : storage.chunksWithData()) {
            chunks.add(Long.toString(k));
        }
        y.set("chunks", chunks);
        List<String> hidden = new ArrayList<>();
        for (UUID u : bossbarHidden) {
            hidden.add(u.toString());
        }
        y.set("bossbar-hidden", hidden);
        try {
            y.save(new File(plugin.getDataFolder(), "state.yml"));
        } catch (IOException ex) {
            plugin.getLogger().log(Level.WARNING, "Не удалось сохранить state.yml", ex);
        }
        File front = new File(plugin.getDataFolder(), "frontier.bin");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                new GZIPOutputStream(new FileOutputStream(front))))) {
            out.writeInt(frontier.size());
            for (int i = 0; i < frontier.size(); i++) {
                out.writeLong(frontier.get(i));
            }
        } catch (IOException ex) {
            plugin.getLogger().log(Level.WARNING, "Не удалось сохранить frontier.bin", ex);
        }
    }

    // ================================================================
    //  Форматирование
    // ================================================================

    public static String number(long n) {
        return String.format(Locale.ROOT, "%,d", n).replace(',', ' ');
    }

    public static String trim(double v) {
        if (v == Math.rint(v)) {
            return Long.toString((long) v);
        }
        return String.format(Locale.ROOT, "%.2f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    public static String formatTime(long seconds) {
        seconds = Math.max(0, seconds);
        long h = seconds / 3600;
        long m = (seconds % 3600) / 60;
        long sec = seconds % 60;
        StringBuilder sb = new StringBuilder();
        if (h > 0) {
            sb.append(h).append("ч ");
        }
        if (m > 0) {
            sb.append(m).append("м ");
        }
        if (sec > 0 || sb.length() == 0) {
            sb.append(sec).append("с");
        }
        return sb.toString().trim();
    }
}
