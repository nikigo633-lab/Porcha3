package me.corruption.armor;

import me.corruption.CorruptionPlugin;
import me.corruption.Settings;
import me.corruption.item.CItem;
import me.corruption.item.Items;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Очищенная броня: пока она надета, порча не вредит игроку. Каждый кусок изнашивается,
 * когда игрок ходит по порче (прочность замедляет износ). Каждый недостающий кусок —
 * плюс 25% урона порчи; без брони порча действует в полную силу.
 */
public final class PurifiedArmor {

    private static final EquipmentSlot[] SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final CItem[] PIECES = {
            CItem.PURIFIED_HELMET, CItem.PURIFIED_CHESTPLATE, CItem.PURIFIED_LEGGINGS, CItem.PURIFIED_BOOTS};

    private static final class Track {
        Location last;
        boolean lastOn;
        double distance;
        int idle;
        double damage;
    }

    private final CorruptionPlugin plugin;
    private final Map<UUID, Track> tracks = new HashMap<>();

    public PurifiedArmor(CorruptionPlugin plugin) {
        this.plugin = plugin;
    }

    private Settings s() {
        return plugin.settings();
    }

    private Items items() {
        return plugin.items();
    }

    /** Сколько кусков очищенной брони надето (0–4). */
    public int pieces(Player p) {
        PlayerInventory inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < SLOTS.length; i++) {
            if (items().identify(inv.getItem(SLOTS[i])) == PIECES[i]) {
                n++;
            }
        }
        return n;
    }

    public void forget(Player p) {
        tracks.remove(p.getUniqueId());
    }

    /** Раз в секунду для каждого игрока: частицы брони. */
    public void particles(Player p, int pieces, boolean onCorruption) {
        if (!s().armorParticles || pieces <= 0) {
            return;
        }
        Location l = p.getLocation().add(0, 1, 0);
        p.getWorld().spawnParticle(Particle.END_ROD, l, pieces, 0.35, 0.5, 0.35, 0.005);
        if (onCorruption) {
            p.getWorld().spawnParticle(Particle.WAX_OFF, p.getLocation().add(0, 0.1, 0), 2 + pieces * 2,
                    0.4, 0.05, 0.4, 0.3);
        }
    }

    /**
     * Игрок стоит на порче (и не защищён зельем). Изнашивает броню и применяет урон по доле.
     * Возвращает долю урона 0..1 (для надписи).
     */
    public double applyCorruption(Player p) {
        Track tr = tracks.computeIfAbsent(p.getUniqueId(), u -> new Track());
        Location now = p.getLocation();
        double moved = 0;
        if (tr.last != null && tr.lastOn && tr.last.getWorld().equals(now.getWorld())) {
            moved = tr.last.distance(now);
            if (moved > 30) {
                moved = 0; // телепорт
            }
        }
        tr.last = now;
        tr.lastOn = true;

        int pieces = pieces(p);
        if (pieces > 0) {
            wear(p, tr, moved);
            pieces = pieces(p); // кусок мог сломаться
        }
        double share = (4 - pieces) * 0.25;
        if (pieces == 0) {
            for (PotionEffect effect : s().debuffEffects) {
                p.addPotionEffect(effect);
            }
            return 1;
        }
        if (share <= 0) {
            return 0;
        }
        tr.damage += s().armorDamagePerSecond * share;
        if (tr.damage >= 1) {
            double dmg = Math.floor(tr.damage);
            tr.damage -= dmg;
            p.damage(dmg, DamageSource.builder(DamageType.WITHER).build());
        }
        if (share >= s().armorEffectsFromShare) {
            for (PotionEffect effect : s().armorPartialEffects) {
                p.addPotionEffect(effect);
            }
        }
        return share;
    }

    /** Игрок сошёл с порчи. */
    public void offCorruption(Player p) {
        Track tr = tracks.get(p.getUniqueId());
        if (tr != null) {
            tr.lastOn = false;
            tr.last = p.getLocation();
            tr.idle = 0;
        }
    }

    private void wear(Player p, Track tr, double moved) {
        int points = 0;
        if (s().armorWearBlocksPerPoint > 0) {
            tr.distance += moved;
            points = (int) Math.floor(tr.distance / s().armorWearBlocksPerPoint);
            tr.distance -= points * s().armorWearBlocksPerPoint;
        }
        if (moved < 0.3) {
            tr.idle++;
            if (s().armorIdleWearSeconds > 0 && tr.idle >= s().armorIdleWearSeconds) {
                points++;
                tr.idle = 0;
            }
        } else {
            tr.idle = 0;
        }
        if (points <= 0) {
            return;
        }
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < SLOTS.length; i++) {
            ItemStack item = inv.getItem(SLOTS[i]);
            if (items().identify(item) == PIECES[i]) {
                // Учитывает зачарование «Прочность» и ломает предмет с анимацией.
                p.damageItemStack(SLOTS[i], points);
            }
        }
    }
}
