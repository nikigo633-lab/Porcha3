package me.corruption.meteor;

import me.corruption.core.CorruptionManager;
import me.corruption.util.BlockJob;
import me.corruption.util.Weighted;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;

import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Работа с землёй: поиск поверхности, кратеры, безопасное разрушение блоков. */
final class Terrain {

    private static final Set<Material> CONTAINERS = EnumSet.noneOf(Material.class);

    static {
        for (String name : new String[]{"CHEST", "TRAPPED_CHEST", "BARREL", "FURNACE", "BLAST_FURNACE", "SMOKER",
                "HOPPER", "DROPPER", "DISPENSER", "BREWING_STAND", "JUKEBOX", "CAMPFIRE", "SOUL_CAMPFIRE",
                "CHISELED_BOOKSHELF", "DECORATED_POT", "CRAFTER", "LECTERN", "SHELF"}) {
            Material m = Material.matchMaterial(name);
            if (m != null) {
                CONTAINERS.add(m);
            }
        }
        for (Material m : Material.values()) {
            if (!m.isLegacy() && m.isBlock() && (m.name().endsWith("SHULKER_BOX") || m.name().endsWith("_SHELF"))) {
                CONTAINERS.add(m);
            }
        }
    }

    private final World world;
    private final CorruptionManager corruption;
    private final MeteorSettings ms;
    private final Random rnd;

    Terrain(World world, CorruptionManager corruption, MeteorSettings ms, Random rnd) {
        this.world = world;
        this.corruption = corruption;
        this.ms = ms;
        this.rnd = rnd;
    }

    /** Высота поверхности (без листвы и стволов). */
    int groundY(int x, int z) {
        int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        int min = Math.max(world.getMinHeight(), y - 40);
        while (y > min) {
            Material m = world.getBlockAt(x, y, z).getType();
            if (m == Material.WATER || (m.isSolid() && !Tag.LOGS.isTagged(m) && !Tag.LEAVES.isTagged(m))) {
                break;
            }
            y--;
        }
        return y;
    }

    /**
     * Убрать блок ради кратера или метеорита. Неразрушимые блоки и эпицентр не трогаем.
     * @return true, если на этом месте можно ставить новый блок
     */
    boolean clear(Block block, boolean toAir) {
        Material m = block.getType();
        if (m.isAir()) {
            return true;
        }
        if (m.getHardness() < 0) {
            return false;
        }
        if (!corruption.meteorClear(block)) {
            return false;
        }
        if (ms.dropContainerItems && CONTAINERS.contains(m)) {
            corruption.dropContents(block);
        }
        if (toAir) {
            block.setType(Material.AIR, false);
        }
        return true;
    }

    /**
     * Кратер в форме чаши. Работа ставится в очередь по столбцам.
     *
     * @param sculkFloor доля скалка на дне (жилы метеорита «пачкают» кратер)
     * @param infectFloor true: скалк на дне — это заражение порчи (запоминает исходный блок)
     * @param debris     сюда складываются блоки поверхности для разлетающихся обломков
     */
    void crater(BlockJob job, int cx, int cy, int cz, double radius, double depth, int capHeight,
                double sculkFloor, boolean infectFloor, Weighted<BlockData> sculk, List<BlockData> debris) {
        int ext = (int) Math.ceil(radius * 1.45);
        double rimH = depth * ms.rimHeightMult;
        double ph1 = rnd.nextDouble() * Math.PI * 2;
        double ph2 = rnd.nextDouble() * Math.PI * 2;
        for (int dx = -ext; dx <= ext; dx++) {
            for (int dz = -ext; dz <= ext; dz++) {
                double ang = Math.atan2(dz, dx);
                // Неровный край кратера.
                double edge = radius * (1 + 0.08 * Math.sin(3 * ang + ph1) + 0.05 * Math.sin(7 * ang + ph2));
                double d = Math.sqrt(dx * dx + dz * dz);
                int x = cx + dx;
                int z = cz + dz;
                if (d <= edge) {
                    double k = d / edge;
                    int bottom = (int) Math.round(cy - depth * (1 - k * k));
                    int top = cy + capHeight;
                    job.add(w -> carveColumn(x, z, bottom, top, sculkFloor, infectFloor, sculk, debris));
                } else if (d <= edge * 1.45 && rimH >= 0.5) {
                    double t = 1 - Math.abs(d - edge * 1.15) / (edge * 0.3);
                    int h = (int) Math.round(rimH * Math.max(0, t) + (rnd.nextDouble() - 0.5) * 0.8);
                    if (h > 0) {
                        job.add(w -> rimColumn(x, z, cy, h));
                    }
                }
            }
        }
    }

    private void carveColumn(int x, int z, int bottom, int top, double sculkFloor, boolean infectFloor,
                             Weighted<BlockData> sculk, List<BlockData> debris) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            return;
        }
        int maxY = Math.min(top, world.getMaxHeight() - 1);
        int minY = Math.max(bottom + 1, world.getMinHeight() + 1);
        boolean sampled = false;
        for (int y = maxY; y >= minY; y--) {
            Block block = world.getBlockAt(x, y, z);
            if (block.getType().isAir()) {
                continue;
            }
            if (!sampled && debris != null && debris.size() < 400 && block.getType().isSolid()) {
                debris.add(block.getBlockData());
                sampled = true;
            }
            clear(block, true);
        }
        // Деревья над кратером не должны висеть в воздухе.
        for (int y = maxY + 1; y <= Math.min(maxY + 24, world.getMaxHeight() - 1); y++) {
            Block block = world.getBlockAt(x, y, z);
            Material m = block.getType();
            if (Tag.LOGS.isTagged(m) || Tag.LEAVES.isTagged(m)) {
                clear(block, true);
            }
        }
        // Дно кратера: обожжённая порода, местами скалк.
        if (bottom <= world.getMinHeight()) {
            return;
        }
        Block floor = world.getBlockAt(x, bottom, z);
        Material fm = floor.getType();
        if (!fm.isSolid() || fm.getHardness() < 0) {
            return;
        }
        if (sculkFloor > 0 && rnd.nextDouble() < sculkFloor) {
            if (infectFloor) {
                if (corruption.canInfect(x, bottom, z, false)) {
                    corruption.infect(x, bottom, z, true);
                }
            } else if (corruption.meteorClear(floor)) {
                floor.setBlockData(sculk.pick(rnd), false);
            }
        } else if (rnd.nextDouble() < ms.craterFloorChance && corruption.meteorClear(floor)) {
            floor.setBlockData(ms.craterFloor.pick(rnd), false);
        }
    }

    private void rimColumn(int x, int z, int cy, int h) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            return;
        }
        int gy = groundY(x, z);
        if (Math.abs(gy - cy) > 12) {
            return;
        }
        Block surface = world.getBlockAt(x, gy, z);
        Material sm = surface.getType();
        BlockData fill;
        if (sm == Material.GRASS_BLOCK || sm == Material.DIRT || sm == Material.PODZOL || sm == Material.MYCELIUM) {
            fill = (rnd.nextDouble() < 0.5 ? Material.COARSE_DIRT : Material.DIRT).createBlockData();
        } else if (sm.isSolid() && sm.getHardness() >= 0 && !sm.hasGravity()) {
            fill = rnd.nextDouble() < 0.3 ? ms.craterFloor.pick(rnd) : surface.getBlockData();
        } else {
            fill = Material.GRAVEL.createBlockData();
        }
        for (int i = 1; i <= h; i++) {
            Block b = world.getBlockAt(x, gy + i, z);
            if (b.getY() >= world.getMaxHeight()) {
                break;
            }
            if (!b.getType().isAir() && !b.isReplaceable()) {
                continue;
            }
            if (clear(b, false)) {
                b.setBlockData(fill, false);
            }
        }
    }
}
