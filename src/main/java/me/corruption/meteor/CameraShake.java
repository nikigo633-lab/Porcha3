package me.corruption.meteor;

import io.papermc.paper.math.Angle;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Тряска камеры (землетрясение). Камера дёргается на небольшие относительные углы,
 * поэтому не мешает игроку поворачивать голову и не телепортирует его.
 * При сильной тряске ещё наклоняется экран, как при ударе, и с земли поднимается пыль.
 */
public final class CameraShake {

    private static final class State {
        double strength;
        int ticksLeft;
        int totalTicks;
        float lastYaw;
        float lastPitch;
    }

    private final Plugin plugin;
    private final Map<UUID, State> states = new HashMap<>();
    private final Random rnd = new Random();
    private BukkitTask task;

    public CameraShake(Plugin plugin) {
        this.plugin = plugin;
    }

    /**
     * @param strength сила в градусах (2 = слабо, 8 = сильно, 20 = очень сильно)
     * @param seconds  длительность (тряска плавно затухает)
     */
    public void shake(Player player, double strength, double seconds) {
        if (strength <= 0.05 || seconds <= 0) {
            return;
        }
        State st = states.computeIfAbsent(player.getUniqueId(), u -> new State());
        int ticks = (int) Math.round(seconds * 20);
        // Новая тряска сильнее текущей — заменяем, иначе продлеваем.
        double current = st.totalTicks > 0 ? st.strength * st.ticksLeft / (double) st.totalTicks : 0;
        if (strength >= current) {
            st.strength = strength;
            st.totalTicks = Math.max(ticks, 1);
            st.ticksLeft = st.totalTicks;
        } else {
            st.ticksLeft = Math.max(st.ticksLeft, ticks);
            st.totalTicks = Math.max(st.totalTicks, st.ticksLeft);
        }
        ensureRunning();
    }

    /** Тряска всем игрокам мира в радиусе, слабее с расстоянием. */
    public void shakeAround(Location center, double strength, double radius, double seconds) {
        if (radius <= 0) {
            return;
        }
        double r2 = radius * radius;
        for (Player p : center.getWorld().getPlayers()) {
            double d2 = p.getLocation().distanceSquared(center);
            if (d2 > r2) {
                continue;
            }
            double k = 1 - Math.sqrt(d2) / radius;
            shake(p, strength * (0.25 + 0.75 * k), seconds * (0.5 + 0.5 * k));
        }
    }

    public void stopAll() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        states.clear();
    }

    private void ensureRunning() {
        if (task == null) {
            task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        }
    }

    private void tick() {
        Iterator<Map.Entry<UUID, State>> it = states.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, State> e = it.next();
            State st = e.getValue();
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null || !p.isOnline() || st.ticksLeft <= 0) {
                if (p != null && p.isOnline() && (st.lastYaw != 0 || st.lastPitch != 0)) {
                    p.setRotation(Angle.relative(-st.lastYaw), Angle.relative(-st.lastPitch));
                }
                it.remove();
                continue;
            }
            double fade = st.ticksLeft / (double) st.totalTicks;
            double amp = st.strength * (0.3 + 0.7 * fade);
            float yaw = (float) ((rnd.nextDouble() * 2 - 1) * amp);
            float pitch = (float) ((rnd.nextDouble() * 2 - 1) * amp * 0.6);
            // Сдвиг относительно прошлого кадра: в среднем взгляд остаётся на месте.
            p.setRotation(Angle.relative(yaw - st.lastYaw), Angle.relative(pitch - st.lastPitch));
            st.lastYaw = yaw;
            st.lastPitch = pitch;

            if (amp >= 4 && st.ticksLeft % 6 == 0) {
                p.sendHurtAnimation(rnd.nextFloat() * 360f);
            }
            if (amp >= 1.5 && st.ticksLeft % 5 == 0) {
                Location l = p.getLocation();
                Block below = l.clone().add(0, -1, 0).getBlock();
                BlockData dust = below.getType().isAir() ? null : below.getBlockData();
                if (dust != null) {
                    p.spawnParticle(Particle.BLOCK, l, (int) Math.min(30, 4 + amp * 2), 2.5, 0.1, 2.5, 0.1, dust);
                }
                if (st.ticksLeft % 20 == 0) {
                    p.playSound(l, Sound.BLOCK_DEEPSLATE_BREAK, (float) Math.min(1, amp / 10), 0.5f);
                }
            }
            st.ticksLeft--;
        }
        if (states.isEmpty() && task != null) {
            task.cancel();
            task = null;
        }
    }
}
