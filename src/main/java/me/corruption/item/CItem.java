package me.corruption.item;

/** Предметы плагина. */
public enum CItem {
    CLEANSING("cleansing"),
    CLEANSING_SPLASH("cleansing_splash"),
    CORRUPTION("corruption"),
    CORRUPTION_SPLASH("corruption_splash"),
    PURIFIED_BLOCK("purified_block"),
    PURIFIED_HELMET("purified_helmet"),
    PURIFIED_CHESTPLATE("purified_chestplate"),
    PURIFIED_LEGGINGS("purified_leggings"),
    PURIFIED_BOOTS("purified_boots");

    public final String id;

    CItem(String id) {
        this.id = id;
    }

    public boolean isArmor() {
        return this == PURIFIED_HELMET || this == PURIFIED_CHESTPLATE || this == PURIFIED_LEGGINGS
                || this == PURIFIED_BOOTS;
    }

    public static CItem byId(String id) {
        for (CItem item : values()) {
            if (item.id.equalsIgnoreCase(id)) {
                return item;
            }
        }
        return null;
    }
}
