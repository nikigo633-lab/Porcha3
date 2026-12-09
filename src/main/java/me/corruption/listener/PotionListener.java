package me.corruption.listener;

import me.corruption.CorruptionPlugin;
import me.corruption.Settings;
import me.corruption.core.CorruptionManager;
import me.corruption.item.CItem;
import me.corruption.item.Items;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

public final class PotionListener implements Listener {

    private final CorruptionPlugin plugin;
    private final CorruptionManager manager;
    private final Items items;
    private final Settings s;

    public PotionListener(CorruptionPlugin plugin) {
        this.plugin = plugin;
        this.manager = plugin.manager();
        this.items = plugin.items();
        this.s = plugin.settings();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrink(PlayerItemConsumeEvent event) {
        CItem type = items.identify(event.getItem());
        if (type == null) {
            return;
        }
        Player player = event.getPlayer();
        Location loc = player.getLocation().add(0, 1, 0);
        if (type == CItem.CLEANSING) {
            for (PotionEffect effect : player.getActivePotionEffects()) {
                player.removePotionEffect(effect.getType());
            }
            manager.grantImmunity(player);
            player.getWorld().spawnParticle(Particle.END_ROD, loc, 25, 0.4, 0.6, 0.4, 0.04);
            player.getWorld().playSound(loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.4f);
        } else if (type == CItem.CORRUPTION) {
            int ticks = s.corruptionDurationSeconds * 20;
            player.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, ticks, 0));
            player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, ticks, 0));
            player.addPotionEffect(new PotionEffect(PotionEffectType.POISON, ticks, s.poisonLevel));
            player.getWorld().spawnParticle(Particle.SCULK_SOUL, loc, 15, 0.3, 0.5, 0.3, 0.02);
            player.getWorld().playSound(loc, Sound.ENTITY_WARDEN_HEARTBEAT, 1f, 0.6f);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSplash(PotionSplashEvent event) {
        CItem type = items.identify(event.getPotion().getItem());
        if (type != CItem.CLEANSING_SPLASH && type != CItem.CORRUPTION_SPLASH) {
            return;
        }
        // Взрывные зелья плагина не накладывают эффектов на существ.
        event.getAffectedEntities().forEach(entity -> event.setIntensity(entity, 0));
        if (!event.getPotion().getWorld().equals(plugin.world())) {
            return;
        }
        Block hit = event.getHitBlock();
        Location center = hit != null ? hit.getLocation() : event.getPotion().getLocation().getBlock().getLocation();
        if (type == CItem.CLEANSING_SPLASH) {
            manager.cleanse(center, s.cleansingSplashRadius, false, false, true);
        } else {
            manager.splashInfect(center, s.corruptionSplashRadius);
        }
    }
}
