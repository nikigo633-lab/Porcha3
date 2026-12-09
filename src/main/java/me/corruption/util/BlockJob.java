package me.corruption.util;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Очередь тяжёлых операций с блоками, которая выполняется по кусочку каждый тик
 * с ограничением по времени. Нужна, чтобы огромный кратер не подвесил сервер.
 * Все задания выполняются строго по порядку.
 */
public final class BlockJob {

    /** Одна операция над блоком. */
    @FunctionalInterface
    public interface Op {
        void run(World world);
    }

    private final Plugin plugin;
    private final World world;
    private final Deque<Object> queue = new ArrayDeque<>();
    private BukkitTask task;
    private double msPerTick;

    public BlockJob(Plugin plugin, World world, double msPerTick) {
        this.plugin = plugin;
        this.world = world;
        this.msPerTick = msPerTick;
    }

    public void setMsPerTick(double msPerTick) {
        this.msPerTick = Math.max(1, msPerTick);
    }

    /** Добавить операцию в конец очереди. */
    public void add(Op op) {
        queue.addLast(op);
        ensureRunning();
    }

    /** Добавить действие, которое выполнится, когда всё добавленное ранее будет сделано. */
    public void then(Runnable runnable) {
        queue.addLast(runnable);
        ensureRunning();
    }

    public int pending() {
        return queue.size();
    }

    public boolean isIdle() {
        return queue.isEmpty();
    }

    /** Выполнить всё сразу (при выключении сервера). */
    public void flush() {
        while (!queue.isEmpty()) {
            runOne(queue.pollFirst());
        }
        stop();
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void ensureRunning() {
        if (task == null && plugin.isEnabled()) {
            task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        }
    }

    private void tick() {
        long deadline = System.nanoTime() + (long) (msPerTick * 1_000_000L);
        int n = 0;
        while (!queue.isEmpty()) {
            if ((++n & 31) == 0 && System.nanoTime() > deadline) {
                return;
            }
            Object next = queue.pollFirst();
            runOne(next);
            if (next instanceof Runnable && System.nanoTime() > deadline) {
                return;
            }
        }
        stop();
    }

    private void runOne(Object next) {
        try {
            if (next instanceof Op op) {
                op.run(world);
            } else if (next instanceof Runnable r) {
                r.run();
            }
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Ошибка при изменении блоков: " + ex);
        }
    }
}
