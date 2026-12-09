package me.corruption.listener;

import me.corruption.CorruptionPlugin;
import me.corruption.Settings;
import me.corruption.core.CorruptionManager;
import me.corruption.data.ChunkStore;
import me.corruption.item.CItem;
import me.corruption.item.Items;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.entity.EntityExplodeEvent;

import java.util.Iterator;
import java.util.List;

public final class BlockListener implements Listener {

    private static final BlockFace[] FACES = {
            BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};

    private final CorruptionPlugin plugin;
    private final CorruptionManager manager;
    private final Items items;
    private final Settings s;

    public BlockListener(CorruptionPlugin plugin) {
        this.plugin = plugin;
        this.manager = plugin.manager();
        this.items = plugin.items();
        this.s = plugin.settings();
    }

    private boolean inWorld(Block block) {
        return block.getWorld().equals(plugin.world());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!inWorld(block)) {
            return;
        }
        Player player = event.getPlayer();
        int flags = manager.flagsAt(block);
        if (flags == -1) {
            if (s.epicenterProtect && manager.inEpicenter(block.getX(), block.getY(), block.getZ())
                    && !player.hasPermission("corruption.admin")) {
                event.setCancelled(true);
                player.sendMessage(s.prefixed("epicenter-protected"));
            }
            return;
        }
        if ((flags & ChunkStore.F_PURIFIED) != 0) {
            event.setDropItems(false);
            if (player.getGameMode() != GameMode.CREATIVE) {
                block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5),
                        items.create(CItem.PURIFIED_BLOCK, 1));
            }
            manager.removePurified(block);
            return;
        }
        if ((flags & (ChunkStore.F_EPICENTER | ChunkStore.F_HOLE)) != 0 && s.epicenterProtect
                && !player.hasPermission("corruption.admin")) {
            event.setCancelled(true);
            player.sendMessage(s.prefixed("epicenter-protected"));
            return;
        }
        // Обычный заражённый блок: ванильный дроп скалка, запись удаляем.
        manager.forget(block);
        fixPurifiedNear(block);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlaceProtect(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (!inWorld(block)) {
            return;
        }
        if (s.epicenterProtect && manager.inEpicenter(block.getX(), block.getY(), block.getZ())
                && !event.getPlayer().hasPermission("corruption.admin")) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(s.prefixed("epicenter-protected"));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (!inWorld(block)) {
            return;
        }
        if (items.identify(event.getItemInHand()) == CItem.PURIFIED_BLOCK) {
            manager.placePurified(block);
        } else {
            // Новый блок рядом с порчей тоже будет заражён.
            manager.wakeNeighbors(block.getX(), block.getY(), block.getZ());
        }
        fixPurifiedNear(block);
    }

    /** Через тик возвращает правильное состояние соседним очищенным блокам. */
    private void fixPurifiedNear(Block block) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (BlockFace face : FACES) {
                Block near = block.getRelative(face);
                if (near.getType() == Material.MUSHROOM_STEM) {
                    manager.fixPurified(near);
                }
            }
            if (block.getType() == Material.MUSHROOM_STEM) {
                manager.fixPurified(block);
            }
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onPhysics(BlockPhysicsEvent event) {
        Block block = event.getBlock();
        if (block.getType() == Material.MUSHROOM_STEM && inWorld(block) && manager.isPurified(block)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (touchesTracked(event.getBlocks())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (touchesTracked(event.getBlocks())) {
            event.setCancelled(true);
        }
    }

    private boolean touchesTracked(List<Block> blocks) {
        for (Block block : blocks) {
            if (inWorld(block) && manager.isTracked(block)) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        handleExplosion(event.blockList());
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        handleExplosion(event.blockList());
    }

    private void handleExplosion(List<Block> blocks) {
        Iterator<Block> it = blocks.iterator();
        while (it.hasNext()) {
            Block block = it.next();
            if (!inWorld(block)) {
                continue;
            }
            int flags = manager.flagsAt(block);
            if (flags == -1) {
                if (s.epicenterProtect && manager.inEpicenter(block.getX(), block.getY(), block.getZ())) {
                    it.remove();
                }
                continue;
            }
            if ((flags & ChunkStore.F_PURIFIED) != 0) {
                it.remove();
                block.setType(Material.AIR, false);
                block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5),
                        items.create(CItem.PURIFIED_BLOCK, 1));
                manager.removePurified(block);
            } else if ((flags & (ChunkStore.F_EPICENTER | ChunkStore.F_HOLE)) != 0 && s.epicenterProtect) {
                it.remove();
            } else {
                manager.forget(block);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        Block to = event.getToBlock();
        if (inWorld(to) && manager.isInitialized()) {
            manager.wakeNeighbors(to.getX(), to.getY(), to.getZ());
        }
    }

    /** Катализаторы порчи не распространяют ванильный скалк (иначе исходные блоки потеряются). */
    @EventHandler(ignoreCancelled = true)
    public void onSculkSpread(BlockSpreadEvent event) {
        if (!s.blockVanillaSculk) {
            return;
        }
        Block source = event.getSource();
        if (source.getType() == Material.SCULK_CATALYST && inWorld(source) && manager.isTracked(source)) {
            event.setCancelled(true);
        }
    }
}
