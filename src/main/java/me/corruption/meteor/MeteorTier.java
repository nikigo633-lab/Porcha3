package me.corruption.meteor;

import java.util.Locale;

/** Размеры метеоритов. */
public enum MeteorTier {
    SMALL("small", "маленький"),
    MEDIUM("medium", "средний"),
    LARGE("large", "большой"),
    FINAL("final", "последний");

    public final String id;
    public final String title;

    MeteorTier(String id, String title) {
        this.id = id;
        this.title = title;
    }

    public static MeteorTier byId(String id) {
        if (id == null) {
            return null;
        }
        String lower = id.toLowerCase(Locale.ROOT);
        for (MeteorTier tier : values()) {
            if (tier.id.equals(lower)) {
                return tier;
            }
        }
        return null;
    }

    /** Этапы обычного дождя (без финала). */
    public static final MeteorTier[] STAGES = {SMALL, MEDIUM, LARGE};
}
