package me.corruption.meteor;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Color;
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
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Последний огромный метеорит — кат-сцена, которую каждый видит со своего места:
 * предупреждение и обратный отсчёт, 12 секунд падения с нарастающей тряской,
 * вспышка у всех игроков, огромный кратер, расколотый скалковый метеорит,
 * разлетающийся скалк и волна порчи по округе. Потом в ядре открывается Бездна.
 */
final class FinalMeteor {

    private enum Phase { WARNING, LOADING, FALLING, IMPACT, DONE }

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final Key FLASH_FONT = Key.key("corruption", "flash");
    private static final int START_DELAY = 2;

    private final MeteorManager mm;
    private final MeteorSettings ms;
    private final World world;
    private final Random rnd;
    private final int cx;
    private final int cz;
    private final BossBar bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.RED, BossBar.Overlay.NOTCHED_10);

    private Phase phase = Phase.WARNING;
    private BukkitTask task;
    private int warningLeft;
    private int warningTotal;
    private int ticks;
    private int fallTicks;
    private int segments;
    private int nextKey;
    private int loadWait;
    private FallingModel model;
    private Location center;
    private int groundY;
    private Vector lastPos;

    FinalMeteor(MeteorManager mm, int cx, int cz) {
        this.mm = mm;
        this.ms = mm.ms();
        this.world = mm.world();
        this.rnd = mm.rnd();
        this.cx = cx;
        this.cz = cz;
    }

    private int areaRadius() {
        return Math.max((int) Math.ceil(ms.finalCraterRadius * 1.5), ms.finalSculkCover) + 8;
    }

    void start(int warningSeconds) {
        int r = areaRadius();
        long keep = (warningSeconds + (long) ms.finalFallSeconds + 180) * 1000L;
        for (int x = (cx - r) >> 4; x <= (cx + r) >> 4; x++) {
            for (int z = (cz - r) >> 4; z <= (cz + r) >> 4; z++) {
                mm.loader().request(x, z, 0, keep, true);
            }
        }
        warningTotal = Math.max(0, warningSeconds);
        warningLeft = warningTotal * 20;
        phase = warningTotal > 0 ? Phase.WARNING : Phase.LOADING;
        mm.titleAll(MM.deserialize(mm.settings().raw("final-warning-title")),
                MM.deserialize(mm.settings().raw("final-warning-subtitle")), 10, 80, 20);
        mm.corruption().announce(mm.settings().prefixed("final-warning-chat",
                "x", cx, "z", cz, "time", warningTotal));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.7f, 0.5f);
            p.showBossBar(bar);
        }
        task = Bukkit.getScheduler().runTaskTimer(mm.plugin(), this::tick, 1L, 1L);
    }

    void abort() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (model != null) {
            model.remove();
            model = null;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.hideBossBar(bar);
        }
        phase = Phase.DONE;
    }

    private void tick() {
        switch (phase) {
            case WARNING -> warningTick();
            case LOADING -> loadingTick();
            case FALLING -> fallingTick();
            default -> {
            }
        }
    }

    // ---------------------------------------------------------------- предупреждение

    private void warningTick() {
        int secLeft = (warningLeft + 19) / 20;
        if (warningLeft % 20 == 0) {
            bar.name(MM.deserialize(mm.settings().raw("final-bossbar-warning", "time", secLeft)));
            bar.progress(Math.max(0f, Math.min(1f, warningLeft / (float) Math.max(1, warningTotal * 20))));
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.showBossBar(bar);
            }
            if (secLeft == 30 || secLeft == 10 || (secLeft <= 5 && secLeft > 0)) {
                mm.corruption().announce(mm.settings().prefixed("final-countdown", "time", secLeft));
                for (Player p : world.getPlayers()) {
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1f, 0.5f);
                }
            }
            // Земля дрожит всё сильнее.
            double k = 1 - warningLeft / (double) Math.max(1, warningTotal * 20);
            if (ms.shake) {
                for (Player p : world.getPlayers()) {
                    mm.shake().shake(p, (0.4 + 1.6 * k) * ms.shakeMultiplier, 1.2);
                }
            }
            if (secLeft % 4 == 0) {
                for (Player p : world.getPlayers()) {
                    p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 0.6f + (float) k * 0.4f, 0.5f);
                }
            }
        }
        if (--warningLeft <= 0) {
            phase = Phase.LOADING;
        }
    }

    private boolean craterLoaded() {
        int r = (int) Math.ceil(ms.finalCraterRadius * 1.5) + 4;
        for (int x = (cx - r) >> 4; x <= (cx + r) >> 4; x++) {
            for (int z = (cz - r) >> 4; z <= (cz + r) >> 4; z++) {
                if (!world.isChunkLoaded(x, z)) {
                    return false;
                }
            }
        }
        return true;
    }

    private void loadingTick() {
        if (!craterLoaded() && ++loadWait < 600) {
            return;
        }
        beginFall();
    }

    // ---------------------------------------------------------------- падение

    private void beginFall() {
        int d = ms.finalDiameter;
        double r = d / 2.0;
        groundY = mm.terrain().groundY(cx, cz);
        double floor = groundY - ms.finalCraterDepth;
        center = new Location(world, cx + 0.5, floor + r * 0.35 + 0.5, cz + 0.5);
        double height = Math.max(80, world.getMaxHeight() + ms.spawnHeight + 60 - center.getY());
        double angle = rnd.nextDouble() * Math.PI * 2;
        Vector start = new Vector(Math.cos(angle) * height * 0.35, height, Math.sin(angle) * height * 0.35);
        MeteorSettings.Tier tier = ms.tiers.get(MeteorTier.FINAL);
        model = new FallingModel(center, start, d, null, () -> tier.sculk.pick(rnd), Math.max(ms.viewRange, 16f),
                0.35f, rnd);
        fallTicks = (int) Math.round(ms.finalFallSeconds * 20);
        segments = Math.max(6, Math.min(16, fallTicks / 15));
        nextKey = 0;
        ticks = 0;
        lastPos = start.clone();
        phase = Phase.FALLING;

        mm.titleAll(MM.deserialize(mm.settings().raw("final-fall-title")),
                MM.deserialize(mm.settings().raw("final-fall-subtitle")), 5, 60, 20);
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 1f, 0.4f);
            p.playSound(p.getLocation(), Sound.ITEM_TRIDENT_THUNDER, 1f, 0.5f);
        }
    }

    private int keyTick(int i) {
        return (int) Math.round(i * fallTicks / (double) segments);
    }

    private static double ease(double x) {
        // Сначала медленно (виден издалека), потом всё быстрее.
        return x * x * (0.35 + 0.65 * x);
    }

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

    private void fallingTick() {
        ticks++;
        int at = ticks - START_DELAY;
        if (at >= 0 && nextKey <= segments && at >= keyTick(nextKey)) {
            if (nextKey < segments) {
                int from = keyTick(nextKey);
                int to = keyTick(nextKey + 1);
                model.keyframe(ease(to / (double) fallTicks), Math.max(1, to - from));
            }
            nextKey++;
        }
        double progress = at <= 0 ? 0 : positionProgress(at);
        Vector pos = model.offsetAt(progress);
        Location here = center.clone().add(pos);
        double r = ms.finalDiameter / 2.0;
        double pm = ms.particlesMultiplier;

        Vector step = lastPos.clone().subtract(pos);
        for (int i = 0; i < 4; i++) {
            Location p = here.clone().add(step.clone().multiply(rnd.nextDouble() * 1.5));
            mm.particle(Particle.LARGE_SMOKE, p, (int) (14 * pm), r * 0.55, 0.05);
            mm.particle(Particle.FLAME, p, (int) (14 * pm), r * 0.55, 0.08);
            mm.particle(Particle.SOUL_FIRE_FLAME, p, (int) (10 * pm), r * 0.55, 0.08);
        }
        mm.particle(Particle.SCULK_SOUL, here, (int) (14 * pm), r * 0.6, 0.05);
        mm.particle(Particle.LAVA, here, (int) (6 * pm), r * 0.6, 0);
        if (ticks % 3 == 0) {
            mm.particle(Particle.CAMPFIRE_SIGNAL_SMOKE, here.clone().add(step.clone().multiply(0.7)),
                    (int) (12 * pm), r * 0.4, 0.02);
        }
        if (ticks % 10 == 0) {
            mm.particle(Particle.EXPLOSION, here, (int) (4 * pm), r * 0.6, 0);
        }
        lastPos = pos;

        double k = Math.min(1, at / (double) fallTicks);
        if (ticks % 20 == 0) {
            int left = Math.max(0, (fallTicks - at) / 20);
            bar.name(MM.deserialize(mm.settings().raw("final-bossbar-fall", "time", left)));
            bar.progress((float) Math.max(0, 1 - k));
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.showBossBar(bar);
                p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 0.8f + (float) k * 0.4f, 0.5f + (float) k * 0.3f);
                if (ms.shake) {
                    mm.shake().shake(p, (1 + 7 * k) * ms.shakeMultiplier, 1.3);
                }
            }
            world.playSound(here, Sound.BLOCK_FIRE_AMBIENT, 16f, 0.4f);
        }
        if (at == fallTicks - 40) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_SONIC_CHARGE, 1f, 0.5f);
                p.playSound(p.getLocation(), Sound.ENTITY_GHAST_SHOOT, 1f, 0.3f);
            }
        }
        if (at >= fallTicks) {
            impact();
        }
    }

    // ---------------------------------------------------------------- удар

    private void impact() {
        phase = Phase.IMPACT;
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (model != null) {
            model.remove();
            model = null;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.hideBossBar(bar);
        }
        Location ground = new Location(world, cx + 0.5, groundY + 1, cz + 0.5);
        int d = ms.finalDiameter;
        double r = d / 2.0;

        flash();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Location l = p.getLocation();
            p.playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.4f);
            p.playSound(l, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1f, 0.5f);
            p.playSound(l, Sound.ENTITY_WARDEN_SONIC_BOOM, 1f, 0.5f);
            if (p.getWorld().equals(world) && l.distanceSquared(ground) < 250 * 250) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 140, 0, true, false, true));
            }
        }
        world.playSound(ground, Sound.ENTITY_GENERIC_EXPLODE, 40f, 0.5f);
        world.playSound(ground, Sound.BLOCK_SCULK_SHRIEKER_SHRIEK, 30f, 0.6f);

        double pm = ms.particlesMultiplier;
        for (int i = 0; i < 24; i++) {
            Location p = ground.clone().add((rnd.nextDouble() - 0.5) * r * 2.5, rnd.nextDouble() * r, (rnd.nextDouble() - 0.5) * r * 2.5);
            mm.particle(Particle.EXPLOSION_EMITTER, p, 1, 1, 0);
        }
        mm.particle(Particle.LARGE_SMOKE, ground, (int) (500 * pm), r * 1.2, 0.15);
        mm.particle(Particle.FLAME, ground, (int) (400 * pm), r, 0.25);
        mm.particle(Particle.SCULK_SOUL, ground, (int) (300 * pm), r, 0.1);
        for (int i = 0; i < 12; i++) {
            mm.particle(Particle.SONIC_BOOM, ground.clone().add(0, i * 3, 0), 1, 0, 0);
        }
        for (int i = 0; i < 6; i++) {
            double a = rnd.nextDouble() * Math.PI * 2;
            world.strikeLightningEffect(ground.clone().add(Math.cos(a) * ms.finalCraterRadius, 0,
                    Math.sin(a) * ms.finalCraterRadius));
        }

        if (ms.shake) {
            mm.shake().shakeAround(ground, ms.finalShake * ms.shakeMultiplier, 100000, 8);
        }
        if (ms.damage) {
            damage(ground, ms.finalDangerRadius, ms.finalDamage * ms.damageMultiplier);
        }

        buildCrater();
    }

    /** Белая вспышка у всех игроков: глиф ресурспака на весь экран + вспышки частиц перед глазами. */
    private void flash() {
        if (!ms.finalFlash) {
            return;
        }
        Component white = Component.text("", NamedTextColor.WHITE)
                .font(FLASH_FONT);
        mm.titleAll(white, Component.empty(), 1, 12, 50);
        for (Player p : Bukkit.getOnlinePlayers()) {
            Location eye = p.getEyeLocation();
            Location front = eye.clone().add(eye.getDirection().multiply(0.6));
            p.spawnParticle(Particle.FLASH, front, 6, 0.2, 0.2, 0.2, 0, Color.WHITE);
        }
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
                push = new Vector(0.1, 0, 0.1);
            }
            push.normalize().multiply(1 + 2.5 * k).setY(0.6 + k);
            e.setVelocity(e.getVelocity().add(push));
        }
    }

    // ---------------------------------------------------------------- кратер и осколки

    private void buildCrater() {
        int d = ms.finalDiameter;
        double r = d / 2.0;
        MeteorSettings.Tier tier = ms.tiers.get(MeteorTier.FINAL);
        List<BlockData> debris = new ArrayList<>();
        // 1. Кратер. Дно местами покрыто порчей (запоминает исходный блок).
        if (ms.destroyBlocks) {
            mm.terrain().crater(mm.job(), cx, groundY, cz, ms.finalCraterRadius, ms.finalCraterDepth,
                    Math.max(12, d), 0.45, true, tier.sculk, debris);
        }
        // 2. Расколотый скалковый метеорит.
        buildShell(tier);
        // 3. Обломки скалка во все стороны и волна порчи по округе.
        mm.job().then(() -> {
            List<BlockData> samples = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                samples.add(tier.sculk.pick(rnd));
            }
            if (ms.debris) {
                mm.spawnDebris(center.clone().add(0, r * 0.5, 0), samples,
                        (int) Math.round(ms.finalDebris * ms.debrisMultiplier), 2.2, true);
            }
            mm.addBurning(center.clone().add(0, r * 0.4, 0), r, tier.fireSeconds, 1.0, List.of());
            for (Player p : world.getPlayers()) {
                p.playSound(p.getLocation(), Sound.BLOCK_SCULK_CATALYST_BLOOM, 1f, 0.5f);
            }
        });
        sculkWave();
        mm.job().then(() -> Bukkit.getScheduler().runTaskLater(mm.plugin(), () -> {
            phase = Phase.DONE;
            mm.finalLanded();
        }, Math.max(1, ms.finalEpicenterDelay) * 20L));
    }

    private void buildShell(MeteorSettings.Tier tier) {
        int d = ms.finalDiameter;
        double r = d / 2.0;
        int th = ms.finalShellThickness;
        double mcx = center.getX();
        double mcy = center.getY();
        double mcz = center.getZ();
        int floorY = (int) Math.floor(mcy - r * 0.3);
        double capY = mcy + r * 0.45;
        int cracks = ms.finalCracks;
        double[] crackSin = new double[cracks];
        double[] crackCos = new double[cracks];
        double[] crackMin = new double[cracks];
        for (int i = 0; i < cracks; i++) {
            double a = (i + rnd.nextDouble() * 0.6) * Math.PI / Math.max(1, cracks);
            crackSin[i] = Math.sin(a);
            crackCos[i] = Math.cos(a);
            crackMin[i] = floorY + 2 + rnd.nextInt(Math.max(1, (int) (r * 0.5)));
        }
        // Жилы укреплённого сланца по шуму.
        double ph = rnd.nextDouble() * 10;
        BlockData reinforced = Material.REINFORCED_DEEPSLATE.createBlockData();
        BlockData catalyst = Material.SCULK_CATALYST.createBlockData();
        int ir = (int) Math.ceil(r);
        int baseX = (int) Math.floor(mcx);
        int baseZ = (int) Math.floor(mcz);
        int baseY = (int) Math.floor(mcy);
        for (int dx = -ir; dx <= ir; dx++) {
            for (int dz = -ir; dz <= ir; dz++) {
                int x = baseX + dx;
                int z = baseZ + dz;
                double ox = x + 0.5 - mcx;
                double oz = z + 0.5 - mcz;
                if (ox * ox + oz * oz > r * r) {
                    continue;
                }
                mm.job().add(w -> {
                    if (!w.isChunkLoaded(x >> 4, z >> 4)) {
                        return;
                    }
                    for (int dy = -ir; dy <= ir; dy++) {
                        int y = baseY + dy;
                        if (y <= w.getMinHeight() || y >= w.getMaxHeight()) {
                            continue;
                        }
                        double oy = y + 0.5 - mcy;
                        double dist = Math.sqrt(ox * ox + oy * oy + oz * oz);
                        if (dist > r || y > capY) {
                            continue;
                        }
                        boolean interior = dist < r - th;
                        if (interior && y > floorY) {
                            continue; // полость внутри метеорита (там откроется Бездна)
                        }
                        if (!interior) {
                            boolean gap = false;
                            for (int i = 0; i < cracks; i++) {
                                double pd = Math.abs(-crackSin[i] * ox + crackCos[i] * oz);
                                if (pd < 1.3 && y > crackMin[i]) {
                                    gap = true;
                                    break;
                                }
                            }
                            if (gap) {
                                Block b = w.getBlockAt(x, y, z);
                                if (!b.getType().isAir()) {
                                    mm.terrain().clear(b, true);
                                }
                                continue;
                            }
                        }
                        double vein = Math.sin(ox * 0.31 + ph) + Math.sin(oy * 0.27 + ph * 2) + Math.sin(oz * 0.29 + ph * 3);
                        BlockData data;
                        if (Math.abs(vein) < 0.12) {
                            data = reinforced;
                        } else if (rnd.nextDouble() < 0.04) {
                            data = catalyst;
                        } else {
                            data = tier.sculk.pick(rnd);
                        }
                        mm.corruption().meteorInfect(x, y, z, data);
                    }
                });
            }
        }
        // Пламя и дым из трещин.
        mm.job().then(() -> {
            for (int i = 0; i < 40; i++) {
                double a = rnd.nextDouble() * Math.PI * 2;
                Location p = new Location(world, mcx + Math.cos(a) * r * 0.9, mcy + rnd.nextDouble() * r * 0.4,
                        mcz + Math.sin(a) * r * 0.9);
                mm.particle(Particle.SOUL_FIRE_FLAME, p, 10, 1.5, 0.05);
                mm.particle(Particle.LARGE_SMOKE, p, 6, 1.5, 0.03);
            }
            world.playSound(center, Sound.BLOCK_DEEPSLATE_BREAK, 20f, 0.4f);
        });
    }

    /** Порча расходится волной от кратера, пятнами, всё реже к краю. */
    private void sculkWave() {
        int inner = ms.finalCraterRadius;
        int outer = ms.finalSculkCover;
        if (outer <= inner) {
            return;
        }
        double ph1 = rnd.nextDouble() * 10;
        double ph2 = rnd.nextDouble() * 10;
        List<int[]> columns = new ArrayList<>();
        for (int dx = -outer; dx <= outer; dx++) {
            for (int dz = -outer; dz <= outer; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 <= outer * outer && d2 > (inner - 4) * (inner - 4)) {
                    columns.add(new int[]{dx, dz, d2});
                }
            }
        }
        columns.sort((a, b) -> Integer.compare(a[2], b[2]));
        for (int[] c : columns) {
            int x = cx + c[0];
            int z = cz + c[1];
            double dist = Math.sqrt(c[2]);
            double k = Math.max(0, (dist - inner) / (outer - inner));
            double patch = 0.5 + 0.25 * Math.sin(x * 0.11 + ph1) + 0.25 * Math.sin(z * 0.13 + ph2);
            double chance = (0.9 - 0.82 * k) * (0.4 + 0.9 * patch);
            if (rnd.nextDouble() >= chance) {
                continue;
            }
            mm.job().add(w -> {
                if (!w.isChunkLoaded(x >> 4, z >> 4)) {
                    return;
                }
                int y = mm.terrain().groundY(x, z);
                Block top = w.getBlockAt(x, y, z);
                if (top.getType().isAir()) {
                    return;
                }
                if (mm.corruption().canInfect(x, y, z, false)) {
                    Block above = top.getRelative(0, 1, 0);
                    if (above.isReplaceable() && !above.getType().isAir() && above.getType() != Material.WATER) {
                        above.setType(Material.AIR, false);
                    }
                    mm.corruption().infect(x, y, z, true);
                    if (rnd.nextDouble() < 0.02) {
                        w.spawnParticle(Particle.SCULK_CHARGE_POP, x + 0.5, y + 1.1, z + 0.5, 3, 0.3, 0.1, 0.3, 0.01);
                    }
                }
            });
        }
    }
}
