package me.corruption.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Случайный выбор элемента с весами. */
public final class Weighted<T> {

    private final List<T> items = new ArrayList<>();
    private final List<Double> cumulative = new ArrayList<>();
    private double total;

    public void add(T item, double weight) {
        if (weight <= 0) {
            return;
        }
        total += weight;
        items.add(item);
        cumulative.add(total);
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    public T pick(Random rnd) {
        if (items.isEmpty()) {
            return null;
        }
        double roll = rnd.nextDouble() * total;
        for (int i = 0; i < items.size(); i++) {
            if (roll < cumulative.get(i)) {
                return items.get(i);
            }
        }
        return items.get(items.size() - 1);
    }
}
