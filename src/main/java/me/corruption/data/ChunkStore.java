package me.corruption.data;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Данные порчи для одного чанка: какие блоки заражены и каким был исходный блок.
 * Сохраняется прямо в чанке (PersistentDataContainer), поэтому живёт вместе с миром.
 */
public final class ChunkStore {

    /** Заражение от взрывного зелья порчи: не распространяется само. */
    public static final int F_STATIC = 1;
    /** Блок эпицентра. */
    public static final int F_EPICENTER = 2;
    /** Очищенный блок игрока. */
    public static final int F_PURIFIED = 4;
    /** Выкопанная часть эпицентра (воздух, исходный блок нужен для сброса). */
    public static final int F_HOLE = 8;

    private static final int VERSION = 1;

    private final List<String> palette = new ArrayList<>();
    private final Map<String, Integer> paletteIndex = new HashMap<>();
    /** local -> (paletteIndex << 4) | flags */
    private final Map<Integer, Integer> entries = new HashMap<>();
    private final Set<Integer> purified = new HashSet<>();
    private boolean dirty;

    public static int local(int x, int y, int z) {
        return (x & 15) | ((z & 15) << 4) | ((y + 2048) << 8);
    }

    public static int localX(int local) {
        return local & 15;
    }

    public static int localZ(int local) {
        return (local >> 4) & 15;
    }

    public static int localY(int local) {
        return (local >>> 8) - 2048;
    }

    public static int flags(int raw) {
        return raw & 15;
    }

    /** -1, если блок не отслеживается. */
    public int raw(int x, int y, int z) {
        Integer v = entries.get(local(x, y, z));
        return v == null ? -1 : v;
    }

    public int rawLocal(int local) {
        Integer v = entries.get(local);
        return v == null ? -1 : v;
    }

    public String original(int raw) {
        return palette.get(raw >>> 4);
    }

    public void put(int x, int y, int z, String original, int flags) {
        int local = local(x, y, z);
        Integer idx = paletteIndex.get(original);
        if (idx == null) {
            idx = palette.size();
            palette.add(original);
            paletteIndex.put(original, idx);
        }
        entries.put(local, (idx << 4) | (flags & 15));
        if ((flags & F_PURIFIED) != 0) {
            purified.add(local);
        } else {
            purified.remove(local);
        }
        dirty = true;
    }

    public void setFlags(int x, int y, int z, int flags) {
        int local = local(x, y, z);
        Integer v = entries.get(local);
        if (v == null) {
            return;
        }
        entries.put(local, (v & ~15) | (flags & 15));
        dirty = true;
    }

    public void remove(int x, int y, int z) {
        int local = local(x, y, z);
        if (entries.remove(local) != null) {
            purified.remove(local);
            dirty = true;
        }
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public int size() {
        return entries.size();
    }

    public Set<Integer> purifiedLocals() {
        return purified;
    }

    public boolean isDirty() {
        return dirty;
    }

    public void setDirty(boolean dirty) {
        this.dirty = dirty;
    }

    /** Перебор копии записей: (local, raw). Можно менять хранилище во время перебора. */
    public void forEachCopy(BiConsumer<Integer, Integer> consumer) {
        for (Map.Entry<Integer, Integer> e : new ArrayList<>(entries.entrySet())) {
            consumer.accept(e.getKey(), e.getValue());
        }
    }

    public byte[] serialize() throws IOException {
        // Пересобираем палитру, чтобы выбросить неиспользуемые строки.
        List<String> newPalette = new ArrayList<>();
        Map<String, Integer> newIndex = new HashMap<>();
        Map<Integer, Integer> remapped = new HashMap<>();
        for (Map.Entry<Integer, Integer> e : entries.entrySet()) {
            String orig = palette.get(e.getValue() >>> 4);
            Integer idx = newIndex.get(orig);
            if (idx == null) {
                idx = newPalette.size();
                newPalette.add(orig);
                newIndex.put(orig, idx);
            }
            remapped.put(e.getKey(), (idx << 4) | (e.getValue() & 15));
        }
        palette.clear();
        palette.addAll(newPalette);
        paletteIndex.clear();
        paletteIndex.putAll(newIndex);
        entries.clear();
        entries.putAll(remapped);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(VERSION);
            out.writeInt(palette.size());
            for (String s : palette) {
                out.writeUTF(s);
            }
            out.writeInt(entries.size());
            for (Map.Entry<Integer, Integer> e : entries.entrySet()) {
                out.writeInt(e.getKey());
                out.writeInt(e.getValue());
            }
        }
        return bytes.toByteArray();
    }

    public static ChunkStore deserialize(byte[] data) throws IOException {
        ChunkStore store = new ChunkStore();
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            int version = in.readByte();
            if (version != VERSION) {
                throw new IOException("Unknown corruption data version " + version);
            }
            int paletteSize = in.readInt();
            for (int i = 0; i < paletteSize; i++) {
                String s = in.readUTF();
                store.palette.add(s);
                store.paletteIndex.put(s, i);
            }
            int count = in.readInt();
            for (int i = 0; i < count; i++) {
                int local = in.readInt();
                int raw = in.readInt();
                store.entries.put(local, raw);
                if ((raw & F_PURIFIED) != 0) {
                    store.purified.add(local);
                }
            }
        }
        return store;
    }
}
