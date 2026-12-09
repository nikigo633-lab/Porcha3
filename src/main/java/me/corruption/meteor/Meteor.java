package me.corruption.meteor;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Один обычный метеорит: подгрузка места, полёт, удар, кратер, огонь. */
final class Meteor {

    private enum Phase { LOADING, FALLING, DONE }

    private static final int START_DELAY = 2;

    private final MeteorManager mm;
    private final MeteorSettings ms;
    private final MeteorSettings.Tier tier;
    final MeteorTier type;
    private final World world;
    private final Random rnd;
    private final int targetX;
    private final int targetZ;
    private final double sculk;
    private final MeteorShape shape;

    private Phase phase = Phase.LOADING;
    private BukkitTask task;
    private int waited;
    private int t;
    private int fallTicks;
    private int segments;
    private int nextKey;
    private FallingModel model;
    private Location center;
    private int baseX;
    private int baseY;
    private int baseZ;
    private int groundY;
    private double craterRadius;
    private double craterDepth;
    private Vector lastPos;

    Meteor(MeteorManager mm, MeteorTier type, int x, int z, double sculkFraction, boolean withBook) {
        this.mm = mm;
        this.ms = mm.ms();
        this.type = type;
        this.tier = ms.tiers.get(type);
        this.world = mm.world();
        this.rnd = mm.rnd();
        this.targetX = x;
        this.targetZ = z;
        this.sculk = sculkFraction;
        int d = tier.diameterMin + rnd.nextInt(tier.diameterMax - tier.diameterMin + 1);
        this.shape = new MeteorShape(d, tier, sculkFraction, withBook, rnd);
    }

    boolean isDone() {
        return phase == Phase.DONE;
    }

    void launch() {
        int d = shape.diameter;
        craterRadius = Math.max(d / 2.0 + 1, d * tier.craterRadiusMult);
        craterDepth = d * tier.craterDepthMult;
        int r = (int) Math.ceil(craterRadius * 1.5) + 2;
        for (int cx = (targetX - r) >> 4; cx <= (targetX + r) >> 4; cx++) {
            for (int cz = (targetZ - r) >> 4; cz <= (targetZ + r) >> 4; cz++) {
                mm.loader().request(cx, cz, 0, 40_000L, true);
            }
        }
        task = Bukkit.getScheduler().runTaskTimer(mm.plugin(), this::tick, 1L, 1L);
    }

    void cancel() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (model != null) {
            model.remove();
            model = null;
        }
        phase = Phase.DONE;
    }

    private boolean areaLoaded() {
        int r = (int) Math.ceil(craterRadius * 1.5) + 2;
        for (int cx = (targetX - r) >> 4; cx <= (targetX + r) >> 4; cx++) {
            for (int cz = (targetZ - r) >> 4; cz <= (targetZ + r) >> 4; cz++) {
                if (!world.isChunkLoaded(cx, cz)) {
                    return false;
                }
            }
        }
        return true;
    }

    private void tick() {
        if (phase == Phase.LOADING) {
            if (!areaLoaded()) {
                if (++waited > 400) {
                    cancel();
                    mm.meteorFinished(this);
                }
                return;
            }
            begin();
            return;
        }
        if (phase != Phase.FALLING) {
            return;
        }
        t++;
        int at = t - START_DELAY;
        if (at >= 0 && nextKey <= segments && at >= keyTick(nextKey)) {
            // Отправляем следующий ключевой кадр.
            if (nextKey < segments) {
                int from = keyTick(nextKey);
                int to = keyTick(nextKey + 1);
                model.keyframe(ease(to / (double) fallTicks), Math.max(1, to - from));
            }
            nextKey++;
        }
        double progress = at <= 0 ? 0 : positionProgress(at);
        Vector pos = model.offsetAt(progress);
        effectsInFlight(pos);
        if (at >= fallTicks) {
            impact();
        }
    }

    private int keyTick(int i) {
        return (int) Math.round(i * fallTicks / (double) segments);
    }

    private static double ease(double x) {
        return x * x;
    }

    /** Прогресс так же, как его рисует клиент: линейно между ключевыми кадрами. */
    private double positionProgress(int at) {
        for (int i = 0; i < segments; i++) {
            int a = keyTick(i);
            int b = keyTick(i + 1);
            if (at <= b) {
                double pa = ease(a / (double) fallTicks);
                double pb = ease(b / (double) fallTicks);
                return pa + (pb - pa) * ((at - a) / (double) Math.max(1, b - a));
            }
        }
        return 1;
    }

    private void begin() {
        int d = shape.diameter;
        groundY = mm.terrain().groundY(targetX, targetZ);
        double centerY;
        if (ms.destroyBlocks) {
            double floor = groundY - craterDepth;
            centerY = floor + d * 0.55;
        } else {
            centerY = groundY + 1 + d * 0.45;
        }
        baseX = targetX - d / 2;
        baseZ = targetZ - d / 2;
        baseY = (int) Math.floor(centerY - d / 2.0 + 0.5);
        center = new Location(world, baseX + d / 2.0, baseY + d / 2.0, baseZ + d / 2.0);

        double height = Math.max(40, world.getMaxHeight() + ms.spawnHeight - center.getY());
        double angle = rnd.nextDouble() * Math.PI * 2;
        double side = height * ms.slant;
        Vector start = new Vector(Math.cos(angle) * side, height, Math.sin(angle) * side);
        float spin = type == MeteorTier.SMALL ? 2f : type == MeteorTier.MEDIUM ? 1.3f : 0.8f;
        model = new FallingModel(center, start, d, shape, () -> tier.crust.pick(rnd), ms.viewRange, spin, rnd);
        fallTicks = (int) Math.round(ms.fallSeconds * 20);
        segments = Math.max(3, Math.min(10, fallTicks / 8));
        nextKey = 0;
        phase = Phase.FALLING;
        lastPos = start.clone();
        t = 0;

        Location startLoc = center.clone().add(start);
        float volume = (float) Math.min(12, 3 + d);
        world.playSound(startLoc, Sound.ITEM_FIRECHARGE_USE, volume, 0.5f);
        world.playSound(center, Sound.ENTITY_GHAST_SHOOT, volume * 0.6f, 0.4f);
    }

    private void effectsInFlight(Vector pos) {
        int d = shape.diameter;
        double r = d / 2.0;
        double pm = ms.particlesMultiplier;
        Location here = center.clone().add(pos);
        // След между прошлым и текущим положением.
        Vector step = lastPos.clone().subtract(pos);
        for (int i = 0; i < 3; i++) {
            Location p = here.clone().add(step.clone().multiply(rnd.nextDouble()));
            mm.particle(Particle.LARGE_SMOKE, p, (int) Math.ceil((1 + d * 0.6) * pm), r * 0.5, 0.02);
            mm.particle(Particle.FLAME, p, (int) Math.ceil((1 + d) * pm), r * 0.45, 0.03);
        }
        mm.particle(Particle.FLAME, here, (int) Math.ceil((2 + d * 1.5) * pm), r * 0.7, 0.06);
        mm.particle(Particle.LAVA, here, (int) Math.ceil(d * 0.4 * pm), r * 0.6, 0);
        if (sculk > 0.05) {
            mm.particle(Particle.SOUL_FIRE_FLAME, here, (int) Math.ceil(d * 2 * sculk * pm), r * 0.7, 0.04);
            mm.particle(Particle.SCULK_SOUL, here, (int) Math.ceil(d * sculk * pm), r * 0.6, 0.02);
        }
        if (t % 4 == 0) {
            mm.particle(Particle.CAMPFIRE_SIGNAL_SMOKE, here.clone().add(step.clone().multiply(0.5)),
                    (int) Math.ceil(d * 0.5 * pm), r * 0.4, 0.01);
        }
        if (t % 12 == 0) {
            world.playSound(here, Sound.BLOCK_FIRE_AMBIENT, (float) Math.min(8, 2 + d), 0.5f);
        }
        if (t == START_DELAY + fallTicks - 18) {
            world.playSound(center, Sound.ENTITY_GHAST_SHOOT, (float) Math.min(10, 2 + d), 0.3f);
        }
        lastPos = pos;
    }

    private void impact() {
        phase = Phase.DONE;
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (model != null) {
            model.remove();
            model = null;
        }
        int d = shape.diameter;
        double pm = ms.particlesMultiplier;
        Location ground = new Location(world, targetX + 0.5, groundY + 1, targetZ + 0.5);

        // Взрыв
        mm.particle(Particle.EXPLOSION_EMITTER, ground, Math.max(1, d / 3), d * 0.3, 0);
        mm.particle(Particle.EXPLOSION, ground, (int) Math.ceil(d * 3 * pm), d * 0.6, 0);
        mm.particle(Particle.LARGE_SMOKE, ground, (int) Math.ceil(d * 12 * pm), d * 0.8, 0.08);
        mm.particle(Particle.FLAME, ground, (int) Math.ceil(d * 10 * pm), d * 0.6, 0.15);
        mm.particle(Particle.LAVA, ground, (int) Math.ceil(d * 4 * pm), d * 0.5, 0);
        Block under = world.getBlockAt(targetX, groundY, targetZ);
        if (!under.getType().isAir()) {
            mm.particle(Particle.BLOCK, ground, (int) Math.ceil(d * 15 * pm), d * 0.7, 0.3, under.getBlockData());
        }
        float volume = (float) Math.min(16, 2 + d * 1.2);
        world.playSound(ground, Sound.ENTITY_GENERIC_EXPLODE, volume, 0.55f);
        if (type != MeteorTier.SMALL) {
            world.playSound(ground, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, volume, 0.6f);
        }
        if (sculk > 0.2) {
            world.playSound(ground, Sound.ENTITY_WARDEN_SONIC_BOOM, volume * 0.7f, 0.7f);
            world.playSound(ground, Sound.BLOCK_SCULK_CATALYST_BLOOM, volume * 0.5f, 0.6f);
        }

        // Урон и отбрасывание
        if (ms.damage) {
            damage(ground, d * tier.dangerRadiusMult, tier.damage * ms.damageMultiplier);
        }
        // Тряска
        if (ms.shake) {
            mm.shake().shakeAround(ground, tier.shake * ms.shakeMultiplier, tier.shakeRadius, tier.shakeSeconds);
        }

        List<BlockData> debris = new ArrayList<>();
        if (ms.destroyBlocks) {
            int cap = (int) Math.max(6, d * 2.5);
            mm.terrain().crater(mm.job(), targetX, groundY, targetZ, craterRadius, craterDepth, cap,
                    sculk * 0.5, false, tier.sculk, debris);
        }
        placeMeteor();
        mm.job().then(() -> {
            if (ms.debris) {
                int count = (int) Math.round(tier.debris * ms.debrisMultiplier);
                List<BlockData> samples = new ArrayList<>(debris);
                for (int i = 0; i < Math.min(8, shape.size()); i++) {
                    samples.add(shape.data[rnd.nextInt(shape.size())]);
                }
                mm.spawnDebris(center.clone().add(0, d * 0.4, 0), samples, count, 0.5 + d / 10.0, false);
            }
            List<Block> fires = ms.fire ? ignite() : List.of();
            if (tier.fireSeconds > 0) {
                mm.addBurning(center, d / 2.0, tier.fireSeconds, sculk, fires);
            }
            mm.meteorFinished(this);
        });
    }

    private void damage(Location at, double radius, double maxDamage) {
        if (radius <= 0 || maxDamage <= 0) {
            return;
        }
        DamageSource source = DamageSource.builder(DamageType.EXPLOSION).withDamageLocation(at).build();
        for (LivingEntity e : world.getNearbyLivingEntities(at, radius)) {
            if (e instanceof Player p && (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR)) {
                continue;
            }
            double dist = e.getLocation().distance(at);
            if (dist > radius) {
                continue;
            }
            double k = 1 - dist / radius;
            e.damage(maxDamage * Math.pow(k, 1.3), source);
            Vector push = e.getLocation().toVector().subtract(at.toVector());
            if (push.lengthSquared() < 0.01) {
                push = new Vector(rnd.nextDouble() - 0.5, 0, rnd.nextDouble() - 0.5);
            }
            push.normalize().multiply(0.5 + 1.5 * k).setY(0.4 + 0.6 * k);
            e.setVelocity(e.getVelocity().add(push));
        }
    }

    private void placeMeteor() {
        for (int i = 0; i < shape.size(); i++) {
            int x = baseX + shape.xs[i];
            int y = baseY + shape.ys[i];
            int z = baseZ + shape.zs[i];
            BlockData data = shape.data[i];
            boolean chest = i == shape.chestIndex;
            mm.job().add(w -> {
                if (y < w.getMinHeight() || y >= w.getMaxHeight() || !w.isChunkLoaded(x >> 4, z >> 4)) {
                    return;
                }
                Block block = w.getBlockAt(x, y, z);
                if (!ms.destroyBlocks && !block.getType().isAir() && !block.isReplaceable()) {
                    return;
                }
                if (!mm.terrain().clear(block, false)) {
                    return;
                }
                block.setBlockData(data, false);
                if (chest) {
                    mm.fillBookChest(block, type);
                }
            });
        }
    }

    /** Огонь на магме и незерраке сверху метеорита (горит, пока его не потушит плагин). */
    private List<Block> ignite() {
        List<Block> fires = new ArrayList<>();
        for (int i = 0; i < shape.size(); i++) {
            Material m = shape.data[i].getMaterial();
            if (m != Material.MAGMA_BLOCK && m != Material.NETHERRACK) {
                continue;
            }
            Block block = world.getBlockAt(baseX + shape.xs[i], baseY + shape.ys[i], baseZ + shape.zs[i]);
            if (block.getType() != m) {
                continue;
            }
            Block above = block.getRelative(0, 1, 0);
            if (above.getType().isAir() && rnd.nextDouble() < 0.8) {
                above.setType(Material.FIRE, false);
                fires.add(above);
            }
        }
        return fires;
    }
}
