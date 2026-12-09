package me.corruption.core;

import me.corruption.CorruptionPlugin;
import me.corruption.Settings;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.function.IntConsumer;

/**
 * Строит эпицентр с анимацией: круглая яма глубиной 10 блоков с крикунами на дне,
 * стены и гребень из укреплённого глубинного сланца, ковёр скалка с «трещинами» и шипы.
 * Размер не больше 19×19 блоков и 3 блока над землёй.
 */
final class EpicenterBuilder {

    private static final double HOLE_R = 3.2;
    private static final double WALL_R = 4.4;
    private static final double MAX_R = 9.4;
    private static final int DEPTH = 10;
    private static final int EXTENT = 9;

    private record Step(int tick, int x, int y, int z, BlockData data, boolean hole) {
    }

    private final CorruptionPlugin plugin;
    private final CorruptionManager manager;
    private final Settings s;
    private final World world;
    private final ChunkLoader loader;
    private final Random rnd = new Random();

    private final BlockData air = Bukkit.createBlockData(Material.AIR);
    private final BlockData sculk = Bukkit.createBlockData(Material.SCULK);
    private final BlockData catalyst = Bukkit.createBlockData(Material.SCULK_CATALYST);
    private final BlockData reinforced = Bukkit.createBlockData(Material.REINFORCED_DEEPSLATE);
    private final BlockData shrieker;

    EpicenterBuilder(CorruptionPlugin plugin, CorruptionManager manager, Settings s, World world,
                     ChunkLoader loader) {
        this.plugin = plugin;
        this.manager = manager;
        this.s = s;
        this.world = world;
        this.loader = loader;
        this.shrieker = Bukkit.createBlockData("minecraft:sculk_shrieker[can_summon="
                + s.shriekersCanSummon + "]");
    }

    void build(int cx, int cz, IntConsumer onSurfaceY, Runnable done) {
        int minCx = (cx - EXTENT - 2) >> 4;
        int maxCx = (cx + EXTENT + 2) >> 4;
        int minCz = (cz - EXTENT - 2) >> 4;
        int maxCz = (cz + EXTENT + 2) >> 4;
        for (int x = minCx; x <= maxCx; x++) {
            for (int z = minCz; z <= maxCz; z++) {
                loader.request(x, z, 0, 60_000L, true);
            }
        }
        // Ждём загрузки чанков эпицентра, затем запускаем анимацию.
        new BukkitRunnable() {
            int waited = 0;

            @Override
            public void run() {
                boolean all = true;
                for (int x = minCx; x <= maxCx && all; x++) {
                    for (int z = minCz; z <= maxCz; z++) {
                        if (!world.isChunkLoaded(x, z)) {
                            all = false;
                            break;
                        }
                    }
                }
                waited += 5;
                if (all || waited > 600) {
                    cancel();
                    int sy = groundY(cx, cz);
                    onSurfaceY.accept(sy);
                    animate(cx, sy, cz, plan(cx, sy, cz), done);
                }
            }
        }.runTaskTimer(plugin, 1L, 5L);
    }

    private List<Step> plan(int cx, int sy, int cz) {
        List<Step> steps = new ArrayList<>();
        double ph1 = rnd.nextDouble() * Math.PI * 2;
        double ph2 = rnd.nextDouble() * Math.PI * 2;
        double ph3 = rnd.nextDouble() * Math.PI * 2;

        for (int dx = -EXTENT; dx <= EXTENT; dx++) {
            for (int dz = -EXTENT; dz <= EXTENT; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                double ang = Math.atan2(dz, dx);
                double edge = Math.min(MAX_R, 7.6 + 1.1 * Math.sin(3 * ang + ph1)
                        + 0.7 * Math.sin(5 * ang + ph2) + (rnd.nextDouble() - 0.5) * 0.8);
                if (d > edge) {
                    continue;
                }
                int x = cx + dx;
                int z = cz + dz;
                int gy = groundY(x, z);
                if (Math.abs(gy - sy) > 6) {
                    gy = sy;
                }

                if (d <= HOLE_R) {
                    // Яма: копаем сверху вниз слоями.
                    int top = Math.max(gy, sy) + 3;
                    for (int y = top; y >= sy - (DEPTH - 1); y--) {
                        int layer = Math.max(0, sy - y);
                        steps.add(new Step(25 + layer * 5 + (int) (d * 1.5), x, y, z, air, true));
                    }
                    steps.add(new Step(80, x, sy - DEPTH, z, d < 1 ? catalyst : sculk, false));
                } else if (d <= WALL_R) {
                    // Стена ямы из укреплённого сланца, растёт вместе с ямой.
                    for (int y = sy - DEPTH; y <= gy; y++) {
                        int layer = Math.max(0, sy - y);
                        steps.add(new Step(25 + layer * 5, x, y, z, reinforced, false));
                    }
                    // Гребень вокруг ямы: 1–2 блока.
                    int sector = (int) Math.floor((ang + Math.PI) / (Math.PI / 8));
                    int h = (sector % 2 == 0) ? 2 : 1;
                    for (int i = 1; i <= h; i++) {
                        steps.add(new Step(92 + i * 4, x, gy + i, z, reinforced, false));
                    }
                    for (int y = gy + h + 1; y <= gy + 3; y++) {
                        steps.add(new Step(30, x, y, z, air, true));
                    }
                } else {
                    // Ковёр порчи, расходится волной от центра.
                    int t = 30 + (int) ((d - WALL_R) / Math.max(0.1, edge - WALL_R) * 70) + rnd.nextInt(6);
                    for (int y = gy + 1; y <= gy + 3; y++) {
                        steps.add(new Step(t - 1, x, y, z, air, true));
                    }
                    boolean vein = false;
                    for (int k = 0; k < 8; k++) {
                        double a = k * Math.PI / 4 + ph3;
                        double diff = Math.abs(Math.atan2(Math.sin(ang - a), Math.cos(ang - a)));
                        if (diff * d < 0.55) {
                            vein = true;
                            break;
                        }
                    }
                    BlockData top = vein ? reinforced : (rnd.nextDouble() < 0.07 ? catalyst : sculk);
                    steps.add(new Step(t, x, gy, z, top, false));
                    if (d < edge - 1.5) {
                        steps.add(new Step(t + 2, x, gy - 1, z, sculk, false));
                    }
                }
            }
        }

        // Крикуны на дне ямы.
        int[][] shriekers = {{0, 0}, {2, 0}, {-2, 0}, {0, 2}, {0, -2}};
        for (int i = 0; i < shriekers.length; i++) {
            steps.add(new Step(85 + i * 3, cx + shriekers[i][0], sy - DEPTH + 1, cz + shriekers[i][1],
                    shrieker, false));
        }

        // Шипы: 6 штук по кругу, высотой 2–3 блока.
        double ph4 = rnd.nextDouble() * Math.PI * 2;
        for (int j = 0; j < 6; j++) {
            double a = j * Math.PI / 3 + ph4;
            int x = cx + (int) Math.round(Math.cos(a) * 6.3);
            int z = cz + (int) Math.round(Math.sin(a) * 6.3);
            int gy = groundY(x, z);
            if (Math.abs(gy - sy) > 6) {
                gy = sy;
            }
            int h = (j % 2 == 0) ? 3 : 2;
            for (int i = 1; i <= h; i++) {
                BlockData data = (i == h) ? catalyst : reinforced;
                steps.add(new Step(105 + i * 5, x, gy + i, z, data, false));
            }
        }

        steps.sort(Comparator.comparingInt(Step::tick));
        return steps;
    }

    private void animate(int cx, int sy, int cz, List<Step> steps, Runnable done) {
        Location center = new Location(world, cx + 0.5, sy + 1, cz + 0.5);
        Location bottom = new Location(world, cx + 0.5, sy - DEPTH + 2, cz + 0.5);
        int lastTick = steps.isEmpty() ? 0 : steps.get(steps.size() - 1).tick();
        int endTick = Math.max(lastTick, 125) + 10;

        new BukkitRunnable() {
            int t = 0;
            int index = 0;

            @Override
            public void run() {
                if (t == 0) {
                    manager.announceTitle(s.msg("announce-awaken-title"), s.msg("announce-awaken-subtitle"));
                    manager.announce(s.prefixed("announce-awaken-chat"));
                    for (Player p : world.getPlayers()) {
                        p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_EMERGE, 0.8f, 0.6f);
                        if (p.getLocation().distanceSquared(center) < 64 * 64) {
                            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 120, 0, true, false, true));
                        }
                    }
                }
                if (t < 30 && t % 10 == 0) {
                    world.playSound(center, Sound.ENTITY_WARDEN_HEARTBEAT, 3f, 0.7f);
                    world.spawnParticle(Particle.SCULK_SOUL, center, 25, 1.5, 0.5, 1.5, 0.03);
                }

                int particleBudget = 18;
                while (index < steps.size() && steps.get(index).tick() <= t) {
                    Step step = steps.get(index++);
                    BlockData before = world.getBlockAt(step.x(), step.y(), step.z()).getBlockData();
                    manager.epicenterPlace(step.x(), step.y(), step.z(), step.data(), step.hole());
                    if (particleBudget > 0) {
                        Location loc = new Location(world, step.x() + 0.5, step.y() + 0.5, step.z() + 0.5);
                        if (step.hole() && !before.getMaterial().isAir()) {
                            world.spawnParticle(Particle.BLOCK, loc, 8, 0.3, 0.3, 0.3, 0.1, before);
                        } else if (!step.hole()) {
                            world.spawnParticle(Particle.SCULK_CHARGE_POP, loc.add(0, 0.6, 0), 3, 0.3, 0.1, 0.3, 0.01);
                        }
                        particleBudget--;
                    }
                }

                if (t >= 25 && t <= 80 && t % 5 == 0) {
                    world.playSound(center, Sound.BLOCK_DEEPSLATE_BREAK, 2.5f, 0.5f);
                    world.playSound(center, Sound.BLOCK_SCULK_SPREAD, 2f, 0.6f);
                }
                if (t >= 30 && t <= 100 && t % 8 == 0) {
                    world.playSound(center, Sound.BLOCK_SCULK_CATALYST_BLOOM, 2f, 0.7f + rnd.nextFloat() * 0.3f);
                }
                if (t == 85) {
                    world.playSound(bottom, Sound.BLOCK_SCULK_SHRIEKER_SHRIEK, 4f, 0.8f);
                }
                if (t == 120) {
                    world.strikeLightningEffect(center);
                    world.playSound(center, Sound.ENTITY_WARDEN_SONIC_BOOM, 5f, 0.7f);
                    for (int i = 0; i < 8; i++) {
                        world.spawnParticle(Particle.SONIC_BOOM, bottom.clone().add(0, i * 1.5, 0), 1);
                    }
                    world.spawnParticle(Particle.SCULK_SOUL, center, 150, 4, 1.5, 4, 0.05);
                    for (Player p : world.getPlayers()) {
                        if (p.getLocation().distanceSquared(center) < 64 * 64) {
                            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 160, 0, true, false, true));
                        }
                    }
                }
                if (t >= endTick) {
                    cancel();
                    done.run();
                    return;
                }
                t++;
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private int groundY(int x, int z) {
        int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        int min = Math.max(world.getMinHeight(), y - 40);
        while (y > min) {
            Material m = world.getBlockAt(x, y, z).getType();
            if (m == Material.WATER || (m.isSolid() && !Tag.LOGS.isTagged(m) && !Tag.LEAVES.isTagged(m))) {
                break;
            }
            y--;
        }
        return y;
    }
}
