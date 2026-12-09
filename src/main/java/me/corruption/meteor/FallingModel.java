package me.corruption.meteor;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Летящий метеорит из блоков-отображений (BlockDisplay).
 * Все блоки стоят в точке удара, а полёт рисуется сдвигом трансформации с плавной
 * интерполяцией на клиенте. Сервер отправляет только несколько ключевых кадров,
 * поэтому даже большой метеорит почти не нагружает сеть.
 */
final class FallingModel {

    private record Cell(BlockDisplay display, Vector3f offset) {
    }

    private final List<Cell> cells = new ArrayList<>();
    private final Location anchor;
    private final Vector start;
    private final float cellSize;
    private final Vector3f spinAxis;
    private final float totalSpin;

    /**
     * @param anchor  центр метеорита в момент удара
     * @param start   смещение начальной точки от anchor
     * @param shape   состав метеорита (для цвета клеток); для огромного метеорита может быть null
     * @param picker  блок для клетки, если shape == null
     */
    FallingModel(Location anchor, Vector start, int diameter, MeteorShape shape,
                 java.util.function.Supplier<BlockData> picker, float viewRange, float spinTurns, Random rnd) {
        this.anchor = anchor;
        this.start = start;
        double ax = rnd.nextGaussian();
        double ay = rnd.nextGaussian();
        double az = rnd.nextGaussian();
        double len = Math.sqrt(ax * ax + ay * ay + az * az) + 1e-9;
        this.spinAxis = new Vector3f((float) (ax / len), (float) (ay / len), (float) (az / len));
        this.totalSpin = (float) (spinTurns * Math.PI * 2);

        double r = diameter / 2.0;
        List<float[]> offsets = new ArrayList<>();
        List<BlockData> datas = new ArrayList<>();
        if (shape != null && diameter <= 5) {
            // Маленький метеорит: каждый наружный блок как есть.
            cellSize = 1f;
            for (int i = 0; i < shape.size(); i++) {
                if (!shape.surface[i]) {
                    continue;
                }
                offsets.add(new float[]{(float) (shape.xs[i] + 0.5 - r), (float) (shape.ys[i] + 0.5 - r),
                        (float) (shape.zs[i] + 0.5 - r)});
                datas.add(shape.data[i]);
            }
        } else {
            // Крупный метеорит: оболочка из увеличенных блоков, не больше ~8 по диаметру.
            int n = shape == null ? 8 : 6;
            cellSize = (float) (diameter / (double) n);
            for (int gx = 0; gx < n; gx++) {
                for (int gy = 0; gy < n; gy++) {
                    for (int gz = 0; gz < n; gz++) {
                        double ox = (gx + 0.5) * cellSize - r;
                        double oy = (gy + 0.5) * cellSize - r;
                        double oz = (gz + 0.5) * cellSize - r;
                        double dist = Math.sqrt(ox * ox + oy * oy + oz * oz);
                        if (dist > r || dist < r - cellSize * 1.2) {
                            continue;
                        }
                        BlockData data = null;
                        if (shape != null) {
                            int bx = (int) Math.floor(ox + r);
                            int by = (int) Math.floor(oy + r);
                            int bz = (int) Math.floor(oz + r);
                            data = shape.at(bx, by, bz);
                        }
                        if (data == null) {
                            data = picker.get();
                        }
                        offsets.add(new float[]{(float) ox, (float) oy, (float) oz});
                        datas.add(data);
                    }
                }
            }
        }

        World world = anchor.getWorld();
        float size = cellSize * 1.04f;
        for (int i = 0; i < offsets.size(); i++) {
            float[] o = offsets.get(i);
            BlockData data = datas.get(i);
            Vector3f offset = new Vector3f(o[0], o[1], o[2]);
            BlockDisplay display = world.spawn(anchor, BlockDisplay.class, d -> {
                d.setPersistent(false);
                d.setBlock(data);
                d.setViewRange(viewRange);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setShadowRadius(0);
                d.setTeleportDuration(0);
                d.setTransformation(transform(offset, 0f, size));
            });
            cells.add(new Cell(display, offset));
        }
    }

    /** Положение центра метеорита относительно точки удара (прогресс 0..1). */
    Vector offsetAt(double progress) {
        return start.clone().multiply(1 - progress);
    }

    private Transformation transform(Vector3f offset, float progress, float size) {
        Vector pos = offsetAt(progress);
        Quaternionf rot = new Quaternionf().rotateAxis(totalSpin * progress, spinAxis);
        Vector3f corner = new Vector3f(offset).sub(size / 2f, size / 2f, size / 2f);
        rot.transform(corner);
        Vector3f translation = new Vector3f((float) pos.getX(), (float) pos.getY(), (float) pos.getZ()).add(corner);
        return new Transformation(translation, rot, new Vector3f(size, size, size), new Quaternionf());
    }

    /** Ключевой кадр: за ticks тиков клиент плавно доведёт метеорит до прогресса progress. */
    void keyframe(double progress, int ticks) {
        float size = cellSize * 1.04f;
        for (Cell cell : cells) {
            if (!cell.display().isValid()) {
                continue;
            }
            cell.display().setInterpolationDelay(0);
            cell.display().setInterpolationDuration(ticks);
            cell.display().setTransformation(transform(cell.offset(), (float) progress, size));
        }
    }

    void remove() {
        for (Cell cell : cells) {
            cell.display().remove();
        }
        cells.clear();
    }

    int size() {
        return cells.size();
    }
}
