package me.corruption.data;

import me.corruption.util.Pos;
import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/**
 * Кэш данных порчи для загруженных чанков. Запись в чанк делается пачками, а не на каждый блок.
 */
public final class Storage {

    private final Plugin plugin;
    private final World world;
    private final NamespacedKey key;
    private final Map<Long, ChunkStore> cache = new HashMap<>();
    /** Все чанки, где есть данные порчи (нужно для полного сброса). */
    private final Set<Long> chunksWithData = new HashSet<>();

    public Storage(Plugin plugin, World world) {
        this.plugin = plugin;
        this.world = world;
        this.key = new NamespacedKey(plugin, "data");
    }

    public World world() {
        return world;
    }

    public Set<Long> chunksWithData() {
        return chunksWithData;
    }

    /** Данные чанка или null, если чанк не загружен. Чанк не загружает. */
    public ChunkStore get(int cx, int cz) {
        long k = Pos.chunkKey(cx, cz);
        ChunkStore store = cache.get(k);
        if (store != null) {
            return store;
        }
        if (!world.isChunkLoaded(cx, cz)) {
            return null;
        }
        store = read(world.getChunkAt(cx, cz));
        cache.put(k, store);
        return store;
    }

    public ChunkStore at(int x, int z) {
        return get(x >> 4, z >> 4);
    }

    /** Отмечает, что в чанке появились данные. */
    public void markHasData(int cx, int cz) {
        chunksWithData.add(Pos.chunkKey(cx, cz));
    }

    public void onLoad(Chunk chunk) {
        long k = Pos.chunkKey(chunk.getX(), chunk.getZ());
        if (!cache.containsKey(k)) {
            cache.put(k, read(chunk));
        }
    }

    public void onUnload(Chunk chunk) {
        long k = Pos.chunkKey(chunk.getX(), chunk.getZ());
        ChunkStore store = cache.remove(k);
        if (store != null && store.isDirty()) {
            write(chunk, store);
        }
    }

    public void flushDirty() {
        for (Map.Entry<Long, ChunkStore> e : cache.entrySet()) {
            ChunkStore store = e.getValue();
            if (!store.isDirty()) {
                continue;
            }
            int cx = Pos.chunkX(e.getKey());
            int cz = Pos.chunkZ(e.getKey());
            if (world.isChunkLoaded(cx, cz)) {
                write(world.getChunkAt(cx, cz), store);
            }
        }
    }

    private ChunkStore read(Chunk chunk) {
        PersistentDataContainer pdc = chunk.getPersistentDataContainer();
        byte[] data = pdc.get(key, PersistentDataType.BYTE_ARRAY);
        if (data == null) {
            return new ChunkStore();
        }
        try {
            ChunkStore store = ChunkStore.deserialize(data);
            if (!store.isEmpty()) {
                chunksWithData.add(Pos.chunkKey(chunk.getX(), chunk.getZ()));
            }
            return store;
        } catch (IOException ex) {
            plugin.getLogger().log(Level.WARNING, "Не удалось прочитать данные порчи в чанке "
                    + chunk.getX() + "," + chunk.getZ(), ex);
            return new ChunkStore();
        }
    }

    private void write(Chunk chunk, ChunkStore store) {
        PersistentDataContainer pdc = chunk.getPersistentDataContainer();
        long k = Pos.chunkKey(chunk.getX(), chunk.getZ());
        try {
            if (store.isEmpty()) {
                pdc.remove(key);
                chunksWithData.remove(k);
            } else {
                pdc.set(key, PersistentDataType.BYTE_ARRAY, store.serialize());
                chunksWithData.add(k);
            }
            store.setDirty(false);
        } catch (IOException ex) {
            plugin.getLogger().log(Level.WARNING, "Не удалось сохранить данные порчи в чанке "
                    + chunk.getX() + "," + chunk.getZ(), ex);
        }
    }
}
