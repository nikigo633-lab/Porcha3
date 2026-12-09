package me.corruption.meteor;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Состав одного метеорита: шар диаметром D из блоков.
 * Снаружи корка (базальт, магма и т. п.), внутри порода с гнёздами руды,
 * через весь шар идут жилы скалка. Чем дальше дождь, тем больше в метеоритах скалка.
 */
public final class MeteorShape {

    public final int diameter;
    /** Локальные координаты блоков (0..D-1). */
    public final int[] xs;
    public final int[] ys;
    public final int[] zs;
    public final BlockData[] data;
    /** Блок на поверхности шара (есть сосед снаружи). */
    public final boolean[] surface;
    /** Индекс сундука с книгой или -1. */
    public final int chestIndex;
    private final Map<Integer, Integer> index = new HashMap<>();

    private static int key(int x, int y, int z) {
        return (x << 20) | (y << 10) | z;
    }

    private static boolean inside(int x, int y, int z, int d) {
        double c = d / 2.0;
        double dx = x + 0.5 - c;
        double dy = y + 0.5 - c;
        double dz = z + 0.5 - c;
        double r = d / 2.0 + (d <= 3 ? 0.05 : 0.25);
        return dx * dx + dy * dy + dz * dz <= r * r;
    }

    public MeteorShape(int d, MeteorSettings.Tier tier, double sculkFraction, boolean withBook, Random rnd) {
        this.diameter = d;
        List<int[]> cells = new ArrayList<>();
        for (int x = 0; x < d; x++) {
            for (int y = 0; y < d; y++) {
                for (int z = 0; z < d; z++) {
                    if (inside(x, y, z, d)) {
                        cells.add(new int[]{x, y, z});
                    }
                }
            }
        }
        int n = cells.size();
        xs = new int[n];
        ys = new int[n];
        zs = new int[n];
        data = new BlockData[n];
        surface = new boolean[n];
        for (int i = 0; i < n; i++) {
            int[] p = cells.get(i);
            xs[i] = p[0];
            ys[i] = p[1];
            zs[i] = p[2];
            index.put(key(p[0], p[1], p[2]), i);
        }
        int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int i = 0; i < n; i++) {
            for (int[] dir : dirs) {
                int nx = xs[i] + dir[0];
                int ny = ys[i] + dir[1];
                int nz = zs[i] + dir[2];
                if (nx < 0 || ny < 0 || nz < 0 || nx >= d || ny >= d || nz >= d || !inside(nx, ny, nz, d)) {
                    surface[i] = true;
                    break;
                }
            }
        }

        // 1. Жилы скалка: волновой шум, самые «близкие к нулю» точки становятся скалком.
        boolean[] sculk = new boolean[n];
        if (sculkFraction >= 0.999) {
            Arrays.fill(sculk, true);
        } else if (sculkFraction > 0.001) {
            double wave = Math.max(3, Math.min(9, d * 0.6));
            double k = 2 * Math.PI / wave;
            double[][] dirsN = new double[3][3];
            double[] phase = new double[3];
            for (int j = 0; j < 3; j++) {
                double ux = rnd.nextGaussian();
                double uy = rnd.nextGaussian();
                double uz = rnd.nextGaussian();
                double len = Math.sqrt(ux * ux + uy * uy + uz * uz) + 1e-9;
                dirsN[j] = new double[]{ux / len * k, uy / len * k, uz / len * k};
                phase[j] = rnd.nextDouble() * Math.PI * 2;
            }
            double[] noise = new double[n];
            for (int i = 0; i < n; i++) {
                double v = 0;
                for (int j = 0; j < 3; j++) {
                    v += Math.sin(dirsN[j][0] * xs[i] + dirsN[j][1] * ys[i] + dirsN[j][2] * zs[i] + phase[j]);
                }
                noise[i] = Math.abs(v) + rnd.nextDouble() * 0.15;
            }
            double[] sorted = noise.clone();
            Arrays.sort(sorted);
            int count = (int) Math.round(sculkFraction * n);
            double threshold = count <= 0 ? -1 : sorted[Math.min(n - 1, count - 1)];
            for (int i = 0; i < n; i++) {
                sculk[i] = noise[i] <= threshold;
            }
        }

        // 2. Корка и порода.
        for (int i = 0; i < n; i++) {
            if (sculk[i]) {
                data[i] = tier.sculk.pick(rnd);
            } else if (surface[i] && rnd.nextDouble() < tier.crustChance) {
                data[i] = tier.crust.pick(rnd);
            } else {
                data[i] = tier.base.pick(rnd);
            }
        }

        // 3. Гнёзда руды (по 1–5 блоков, в больших метеоритах крупнее).
        if (!tier.ores.isEmpty() && tier.oreDensity > 0) {
            List<Integer> free = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                if (!sculk[i]) {
                    free.add(i);
                }
            }
            int target = (int) Math.round(free.size() * tier.oreDensity);
            int maxCluster = d <= 3 ? 2 : d <= 6 ? 4 : 5;
            boolean[] used = new boolean[n];
            int placed = 0;
            int guard = 0;
            while (placed < target && !free.isEmpty() && guard++ < target * 10 + 20) {
                int start = free.get(rnd.nextInt(free.size()));
                if (used[start]) {
                    continue;
                }
                BlockData ore = tier.ores.pick(rnd);
                int size = 1 + rnd.nextInt(maxCluster);
                int cur = start;
                for (int s = 0; s < size && placed < target; s++) {
                    if (!used[cur] && !sculk[cur]) {
                        used[cur] = true;
                        data[cur] = ore;
                        placed++;
                    }
                    int[] dir = dirs[rnd.nextInt(dirs.length)];
                    Integer next = index.get(key(xs[cur] + dir[0], ys[cur] + dir[1], zs[cur] + dir[2]));
                    if (next != null) {
                        cur = next;
                    }
                }
            }
        }

        // 4. Сундук с книгой в самой середине.
        int chest = -1;
        if (withBook && n > 0) {
            double c = (d - 1) / 2.0;
            double best = Double.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                double dist = Math.pow(xs[i] - c, 2) + Math.pow(ys[i] - c, 2) + Math.pow(zs[i] - c, 2);
                if (dist < best) {
                    best = dist;
                    chest = i;
                }
            }
            data[chest] = Bukkit.createBlockData(Material.CHEST);
        }
        chestIndex = chest;
    }

    public int size() {
        return xs.length;
    }

    /** Блок по локальным координатам или null. */
    public BlockData at(int x, int y, int z) {
        Integer i = index.get(key(x, y, z));
        return i == null ? null : data[i];
    }
}
