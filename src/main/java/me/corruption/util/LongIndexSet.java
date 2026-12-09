package me.corruption.util;

import java.util.Arrays;
import java.util.Random;

/**
 * Множество long-значений с быстрым добавлением, удалением и выбором случайного элемента.
 * Используется для «фронта» порчи: заражённых блоков, у которых ещё есть незаражённые соседи.
 */
public final class LongIndexSet {

    private static final long EMPTY = Long.MIN_VALUE;

    private long[] table;
    private int[] slotIndex;
    private int mask;
    private long[] list;
    private int size;

    public LongIndexSet() {
        clear();
    }

    public void clear() {
        table = new long[1024];
        Arrays.fill(table, EMPTY);
        slotIndex = new int[1024];
        mask = 1023;
        list = new long[256];
        size = 0;
    }

    public int size() {
        return size;
    }

    public long get(int i) {
        return list[i];
    }

    public long random(Random random) {
        return list[random.nextInt(size)];
    }

    public boolean contains(long key) {
        return find(key) >= 0;
    }

    public boolean add(long key) {
        if (key == EMPTY) {
            return false;
        }
        if ((size + 1) * 2 > table.length) {
            rehash(table.length * 2);
        }
        int i = mix(key) & mask;
        while (true) {
            long t = table[i];
            if (t == EMPTY) {
                break;
            }
            if (t == key) {
                return false;
            }
            i = (i + 1) & mask;
        }
        table[i] = key;
        if (size == list.length) {
            list = Arrays.copyOf(list, size * 2);
        }
        list[size] = key;
        slotIndex[i] = size;
        size++;
        return true;
    }

    public boolean remove(long key) {
        int slot = find(key);
        if (slot < 0) {
            return false;
        }
        int listPos = slotIndex[slot];
        int last = size - 1;
        if (listPos != last) {
            long moved = list[last];
            list[listPos] = moved;
            slotIndex[find(moved)] = listPos;
        }
        size--;
        deleteSlot(slot);
        return true;
    }

    private int find(long key) {
        int i = mix(key) & mask;
        while (true) {
            long t = table[i];
            if (t == EMPTY) {
                return -1;
            }
            if (t == key) {
                return i;
            }
            i = (i + 1) & mask;
        }
    }

    /** Удаление со сдвигом назад, чтобы не оставлять «надгробий». */
    private void deleteSlot(int slot) {
        int i = slot;
        int j = slot;
        while (true) {
            j = (j + 1) & mask;
            long t = table[j];
            if (t == EMPTY) {
                break;
            }
            int home = mix(t) & mask;
            boolean between = (i <= j) ? (i < home && home <= j) : (i < home || home <= j);
            if (between) {
                continue;
            }
            table[i] = t;
            slotIndex[i] = slotIndex[j];
            i = j;
        }
        table[i] = EMPTY;
    }

    private void rehash(int newCapacity) {
        table = new long[newCapacity];
        Arrays.fill(table, EMPTY);
        slotIndex = new int[newCapacity];
        mask = newCapacity - 1;
        for (int k = 0; k < size; k++) {
            long key = list[k];
            int i = mix(key) & mask;
            while (table[i] != EMPTY) {
                i = (i + 1) & mask;
            }
            table[i] = key;
            slotIndex[i] = k;
        }
    }

    private static int mix(long key) {
        long h = key * 0x9E3779B97F4A7C15L;
        return (int) (h ^ (h >>> 32));
    }
}
