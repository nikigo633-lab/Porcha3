package me.corruption.core;

import me.corruption.util.Pos;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Асинхронно подгружает чанки, куда растёт порча, и держит их загруженными ограниченное время.
 * Нужен, чтобы порча росла, даже когда рядом с эпицентром никого нет.
 */
public final class ChunkLoader {

    private final Plugin plugin;
    private final World world;
    private final Map<Long, Long> tickets = new HashMap<>();
    private final Set<Long> loading = new HashSet<>();

    public ChunkLoader(Plugin plugin, World world) {
        this.plugin = plugin;
        this.world = world;
    }

    /**
     * @param limit       максимум чанков, которые плагин держит одновременно
     * @param keepMillis  сколько держать чанк после загрузки
     * @param force       true: игнорировать лимит (для эпицентра и сброса)
     */
    public void request(int cx, int cz, int limit, long keepMillis, boolean force) {
        long k = Pos.chunkKey(cx, cz);
        Long expire = tickets.get(k);
        if (expire != null) {
            tickets.put(k, Math.max(expire, System.currentTimeMillis() + keepMillis));
            return;
        }
        if (loading.contains(k)) {
            return;
        }
        if (!force && tickets.size() + loading.size() >= limit) {
            return;
        }
        loading.add(k);
        world.getChunkAtAsync(cx, cz, true).whenComplete((chunk, error) -> {
            loading.remove(k);
            if (error != null || chunk == null || !plugin.isEnabled()) {
                return;
            }
            chunk.addPluginChunkTicket(plugin);
            tickets.put(k, System.currentTimeMillis() + keepMillis);
        });
    }

    public boolean isPending(int cx, int cz) {
        return loading.contains(Pos.chunkKey(cx, cz));
    }

    public int held() {
        return tickets.size();
    }

    /** Снимает просроченные тикеты. Вызывается раз в секунду. */
    public void tick() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<Long, Long>> it = tickets.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Long, Long> e = it.next();
            if (e.getValue() <= now) {
                world.removePluginChunkTicket(Pos.chunkX(e.getKey()), Pos.chunkZ(e.getKey()), plugin);
                it.remove();
            }
        }
    }

    public void releaseAll() {
        for (long k : tickets.keySet()) {
            world.removePluginChunkTicket(Pos.chunkX(k), Pos.chunkZ(k), plugin);
        }
        tickets.clear();
    }
}
