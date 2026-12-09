package me.corruption.gui;

import me.corruption.CorruptionPlugin;
import me.corruption.core.CorruptionManager;
import me.corruption.item.CItem;
import me.corruption.meteor.MeteorManager;
import me.corruption.meteor.MeteorTier;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Все страницы меню /porcha menu. */
final class Menus {

    private Menus() {
    }

    // ================================================================
    //  Главная
    // ================================================================

    static Menu main(MenuManager mm) {
        return new Menu(mm, "<dark_aqua>☣ Порча — управление", 6, true, m -> {
            CorruptionPlugin plugin = m.plugin();
            CorruptionManager cm = plugin.manager();
            MeteorManager meteors = plugin.meteors();

            m.button(4, () -> {
                List<String> lore = new ArrayList<>();
                lore.addAll(cm.statusLines());
                lore.add("");
                lore.addAll(meteors.statusLines());
                return Menu.icon(Material.CLOCK, "<white>Статус", lore);
            }, (p, c) -> {
            });

            // --- Метеориты ---
            MeteorManager.Phase phase = meteors.phase();
            String meteorName = switch (phase) {
                case IDLE -> "<gold>Начать метеоритный дождь";
                case RUNNING -> "<yellow>Пауза дождя";
                case PAUSED -> "<green>Продолжить дождь";
                case FINAL -> "<red>Падает последний метеорит";
                case DONE -> "<dark_gray>Дождь закончился";
            };
            m.action(10, Material.FIRE_CHARGE, meteorName, List.of(
                    "<gray>Дождь идёт этапами: маленькие → средние → большие,",
                    "<gray>потом последний огромный метеорит в центр мира.",
                    "<gray>После него открывается Бездна и ползёт порча.",
                    "", "<dark_gray>То же, что /porcha start и /porcha stop"), (p, c) -> {
                switch (meteors.phase()) {
                    case IDLE -> {
                        if (!plugin.settings().meteors.enabled) {
                            p.sendMessage(plugin.settings().prefixed("menu-meteors-disabled"));
                        } else {
                            meteors.startPhase(p);
                        }
                    }
                    case RUNNING -> meteors.pause(p);
                    case PAUSED -> meteors.resume(p);
                    default -> {
                    }
                }
            });
            m.action(11, Material.SPECTRAL_ARROW, "<yellow>Следующий этап", List.of(
                    "<gray>Сейчас: <white>" + meteors.currentStage().title,
                    "<gray>После этапа больших — последний метеорит."), (p, c) -> meteors.nextStage(p));
            m.action(12, Material.NETHER_STAR, "<red>Последний метеорит сейчас", List.of(
                    "<gray>Предупреждение, 12 секунд падения, вспышка,",
                    "<gray>кратер и пробуждение порчи в центре мира.",
                    "", "<red>Shift + ЛКМ — запустить"), (p, c) -> {
                if (c == ClickType.SHIFT_LEFT) {
                    p.closeInventory();
                    meteors.startFinal(p);
                }
            });
            m.action(13, Material.STRUCTURE_VOID, "<gray>Без метеоритов", List.of(
                    "<gray>Пропустить дождь и сразу открыть Бездну",
                    "<gray>(как было раньше, без кратера).",
                    "", "<red>Shift + ЛКМ — пропустить"), (p, c) -> {
                if (c == ClickType.SHIFT_LEFT && !cm.isInitialized() && !cm.isBuilding()) {
                    p.closeInventory();
                    meteors.skip();
                    cm.awaken(p);
                }
            });
            testMeteor(m, 14, Material.COBBLESTONE, MeteorTier.SMALL);
            testMeteor(m, 15, Material.IRON_ORE, MeteorTier.MEDIUM);
            testMeteor(m, 16, Material.DIAMOND_ORE, MeteorTier.LARGE);

            // --- Порча ---
            if (!cm.isInitialized()) {
                m.action(19, Material.SCULK_SHRIEKER, "<dark_aqua>Порча ещё не пробудилась", List.of(
                        "<gray>Она проснётся после последнего метеорита.",
                        "", "<red>Shift + ЛКМ — пробудить прямо сейчас"), (p, c) -> {
                    if (c == ClickType.SHIFT_LEFT && !cm.isBuilding()) {
                        p.closeInventory();
                        meteors.skip();
                        cm.awaken(p);
                    }
                });
            } else {
                boolean active = cm.isActive();
                m.action(19, active ? Material.SCULK_CATALYST : Material.SCULK,
                        active ? "<yellow>Остановить распространение" : "<green>Продолжить распространение",
                        List.of("<gray>Порча сейчас " + (active ? "растёт" : "на паузе") + "."), (p, c) -> {
                            if (cm.isActive()) {
                                cm.stop(p);
                            } else {
                                cm.start(p);
                            }
                        });
            }
            m.number(20, Material.SCULK_VEIN, "<aqua>Скорость порчи", "spread.speed", 20, 5, 0, 100000, false,
                    " бл/с", List.of("<gray>Сколько блоков заражается в секунду."));
            m.number(21, Material.LADDER, "<aqua>Вертикаль", "spread.vertical-factor", 0.1, 0.05, 0, 1, false,
                    "", List.of("<gray>0.1 = вверх и вниз в 10 раз медленнее."));
            m.number(22, Material.MAP, "<aqua>Макс. радиус", "spread.max-radius", 0, 50, 0, 30000000, true,
                    "", List.of("<gray>0 = без ограничений."));
            m.toggle(23, "<aqua>Дебаффы на порче", "debuffs.enabled", true, List.of("<gray>Игроки и мобы на порче получают урон."));
            m.toggle(24, "<aqua>Пауза без игроков", "spread.pause-when-empty", false,
                    List.of("<gray>Вкл: без игроков порча стоит.", "<gray>Выкл: растёт, пока работает сервер."));
            m.toggle(25, "<aqua>Объявления в чат", "announce.enabled", true, List.of());

            // --- Разделы ---
            m.link(28, Material.CLOCK, "<gold>Расписание дождя", List.of(
                    "<gray>Длительность этапов, интервалы, сколько за раз."), () -> schedule(mm));
            m.link(29, Material.BLAZE_POWDER, "<gold>Метеориты: эффекты", List.of(
                    "<gray>Ускорение, интенсивность, урон, разрушения,",
                    "<gray>огонь, обломки, тряска, последний метеорит."), () -> meteorParams(mm));
            m.link(30, Material.ANVIL, "<gold>Размеры и сила", List.of(
                    "<gray>Диаметры, урон, кратеры, руда, скалк, книги."), () -> tiers(mm));
            m.link(31, Material.COMPASS, "<gold>Места падения", List.of(
                    "<gray>Возле игроков, по всей карте, вокруг центра."), () -> places(mm));
            m.link(32, Material.SCULK, "<dark_aqua>Порча: подробно", List.of(
                    "<gray>Распространение, мобы, зелья, очищенный блок."), () -> corruption(mm));
            m.link(33, Material.LEATHER_CHESTPLATE, "<aqua>Очищенная броня", List.of(
                    "<gray>Износ, урон по частям, частицы."), () -> armor(mm));
            m.link(34, Material.CHEST, "<white>Предметы", List.of(
                    "<gray>Взять зелья, очищенный блок, броню, книги."), () -> items(mm));

            m.cycle(39, Material.DRAGON_HEAD, "<light_purple>Боссбар", "bossbar", "admins",
                    List.of("admins", "all", "off"), List.of("<gray>Кому показывать полосу статуса."));
            m.action(41, Material.BLAZE_ROD, "<red>Всплеск порчи x3 на 5 минут", List.of(
                    "<gray>Порча временно растёт втрое быстрее."), (p, c) -> cm.surge(3, 300));

            m.action(45, Material.PAPER, "<white>Перечитать config.yml", List.of(
                    "<gray>Если правили файл вручную."), (p, c) -> {
                plugin.reloadSettings();
                p.sendMessage(plugin.settings().prefixed("menu-reloaded"));
            });
            m.action(49, Material.BARRIER, "<red>Закрыть", List.of(), (p, c) -> p.closeInventory());
        });
    }

    private static void testMeteor(Menu m, int slot, Material icon, MeteorTier tier) {
        m.action(slot, icon, "<gold>Тест: " + tier.title + " метеорит", List.of(
                "<gray>Упадёт туда, куда вы смотрите (до 200 блоков).",
                "<red>Осторожно: настоящий урон и кратер!"), (p, c) -> {
            Location at = target(p);
            p.closeInventory();
            if (m.plugin().meteors().launch(tier, at, true)) {
                p.sendMessage(m.plugin().settings().prefixed("menu-test-meteor", "x", at.getBlockX(), "z", at.getBlockZ()));
            }
        });
    }

    static Location target(Player p) {
        Block block = p.getTargetBlockExact(200);
        if (block != null) {
            return block.getLocation();
        }
        Location l = p.getLocation();
        return l.add(l.getDirection().setY(0).normalize().multiply(40));
    }

    // ================================================================
    //  Расписание
    // ================================================================

    static Menu schedule(MenuManager mm) {
        return new Menu(mm, "<gold>☄ Расписание дождя", 6, false, m -> {
            Material[] icons = {Material.COBBLESTONE, Material.IRON_ORE, Material.DIAMOND_ORE};
            double[][] defaults = {{45, 900, 300, 1, 1}, {45, 360, 90, 1, 2}, {40, 120, 20, 1, 4}};
            for (int i = 0; i < MeteorTier.STAGES.length; i++) {
                MeteorTier tier = MeteorTier.STAGES[i];
                String p = "meteors.stages." + tier.id + ".";
                int row = 9 * (i + 1);
                double[] d = defaults[i];
                m.action(row + 1, icons[i], "<white>Этап " + (i + 1) + ": " + tier.title, List.of(
                        "<gray>В этом ряду настройки этапа."), (pl, c) -> {
                });
                m.number(row + 2, Material.CLOCK, "<yellow>Длительность", p + "duration-minutes", d[0], 5, 0, 100000,
                        false, " мин", List.of("<gray>Сколько длится этап."));
                m.number(row + 3, Material.REPEATER, "<yellow>Интервал в начале", p + "interval-start", d[1], 30, 1,
                        100000, false, " с", List.of("<gray>Пауза между падениями в начале этапа."));
                m.number(row + 4, Material.COMPARATOR, "<yellow>Интервал в конце", p + "interval-end", d[2], 10, 1,
                        100000, false, " с", List.of("<gray>Пауза между падениями в конце этапа.",
                                "<gray>Между началом и концом меняется плавно."));
                m.number(row + 5, Material.FIRE_CHARGE, "<yellow>За раз в начале", p + "count-start", d[3], 0.5, 0, 100,
                        false, "", List.of("<gray>Сколько метеоритов падает за один раз.",
                                "<gray>Дробное число = шанс ещё одного."));
                m.number(row + 6, Material.TNT, "<yellow>За раз в конце", p + "count-end", d[4], 0.5, 0, 100,
                        false, "", List.of("<gray>К концу этапа — больше метеоритов сразу."));
            }
            m.number(38, Material.HOPPER, "<yellow>Первый метеорит через", "meteors.first-delay-seconds", 10, 5, 0,
                    3600, true, " с", List.of("<gray>После запуска дождя."));
            m.number(40, Material.SUGAR, "<yellow>Ускорение всего", "meteors.time-scale", 1, 0.25, 0.05, 100, false,
                    "x", List.of("<gray>2 = всё расписание вдвое быстрее."));
            m.number(42, Material.GUNPOWDER, "<yellow>Плавность перехода", "meteors.blend", 0.6, 0.1, 0, 1, false,
                    "", List.of("<gray>Доля метеоритов прошлого размера", "<gray>в начале нового этапа."));
            m.back(49, () -> main(mm));
        });
    }

    // ================================================================
    //  Эффекты метеоритов
    // ================================================================

    static Menu meteorParams(MenuManager mm) {
        return new Menu(mm, "<gold>☄ Метеориты: эффекты", 6, false, m -> {
            m.toggle(10, "<gold>Дождь включён", "meteors.enabled", true, List.of(
                    "<gray>Выкл: /porcha start сразу открывает Бездну."));
            m.number(11, Material.SUGAR, "<gold>Ускорение", "meteors.time-scale", 1, 0.25, 0.05, 100, false, "x",
                    List.of("<gray>Скорость всего расписания."));
            m.number(12, Material.FIRE_CHARGE, "<gold>Интенсивность", "meteors.intensity", 1, 0.25, 0.1, 20, false, "x",
                    List.of("<gray>Множитель числа метеоритов за раз."));
            m.number(13, Material.HOPPER, "<gold>Макс. в воздухе", "meteors.max-falling", 12, 1, 1, 100, true, "",
                    List.of("<gray>Защита от лагов в самом хаосе."));
            m.number(14, Material.FEATHER, "<gold>Время падения", "meteors.fall-seconds", 4, 0.5, 1, 30, false, " с",
                    List.of("<gray>От пика неба до земли."));
            m.number(15, Material.TRIPWIRE_HOOK, "<gold>Наклон полёта", "meteors.slant", 0.45, 0.05, 0, 2, false, "",
                    List.of("<gray>0 = строго вертикально."));
            m.number(16, Material.ENDER_EYE, "<gold>Дальность видимости", "meteors.view-range", 8, 1, 1, 32, false, "",
                    List.of("<gray>Множитель дальности прорисовки метеорита."));

            m.toggle(19, "<red>Урон", "meteors.damage", true, List.of("<gray>Урон существам рядом с ударом."));
            m.number(20, Material.IRON_SWORD, "<red>Множитель урона", "meteors.damage-multiplier", 1, 0.1, 0, 100,
                    false, "x", List.of());
            m.toggle(21, "<red>Разрушения", "meteors.destroy-blocks", true, List.of("<gray>Кратеры. Выкл: метеорит", "<gray>просто ложится на землю."));
            m.toggle(22, "<red>Огонь", "meteors.fire", true, List.of("<gray>Метеорит горит после падения."));
            m.toggle(23, "<red>Обломки", "meteors.debris", true, List.of("<gray>Блоки разлетаются в стороны."));
            m.number(24, Material.GRAVEL, "<red>Множитель обломков", "meteors.debris-multiplier", 1, 0.25, 0, 10,
                    false, "x", List.of());
            m.toggle(25, "<red>Вещи из сундуков", "meteors.drop-container-items", true,
                    List.of("<gray>Вкл: содержимое разрушенных", "<gray>сундуков выпадает, а не пропадает."));

            m.toggle(28, "<yellow>Тряска камеры", "meteors.shake", true, List.of());
            m.number(29, Material.SLIME_BALL, "<yellow>Сила тряски", "meteors.shake-multiplier", 1, 0.25, 0, 10, false,
                    "x", List.of());
            m.number(30, Material.BLAZE_POWDER, "<yellow>Частицы", "meteors.particles-multiplier", 1, 0.25, 0, 10,
                    false, "x", List.of("<gray>Меньше — легче для слабых ПК."));
            m.number(31, Material.WRITABLE_BOOK, "<yellow>Шанс книг", "meteors.books-chance-multiplier", 1, 0.25, 0,
                    100, false, "x", List.of("<gray>Множитель шанса книги-подсказки."));
            m.toggle(32, "<yellow>Объявлять этапы", "meteors.announce-stages", true, List.of());
            m.number(33, Material.REDSTONE, "<yellow>Лимит мс за тик", "meteors.max-ms-per-tick", 15, 1, 1, 45, false,
                    " мс", List.of("<gray>Сколько времени за тик можно тратить", "<gray>на кратеры (защита от лагов)."));

            m.number(37, Material.BELL, "<dark_red>Финал: предупреждение", "meteors.final.warning-seconds", 60, 5, 0,
                    3600, true, " с", List.of("<gray>Обратный отсчёт перед падением."));
            m.number(38, Material.FEATHER, "<dark_red>Финал: падение", "meteors.final.fall-seconds", 12, 1, 2, 60,
                    false, " с", List.of());
            m.number(39, Material.SCULK_CATALYST, "<dark_red>Финал: диаметр", "meteors.final.diameter", 40, 2, 8, 80,
                    true, "", List.of());
            m.number(40, Material.BOWL, "<dark_red>Финал: радиус кратера", "meteors.final.crater-radius", 52, 2, 6,
                    120, true, "", List.of());
            m.number(41, Material.IRON_SHOVEL, "<dark_red>Финал: глубина кратера", "meteors.final.crater-depth", 18, 1,
                    2, 60, true, "", List.of());
            m.number(42, Material.NETHERITE_SWORD, "<dark_red>Финал: урон", "meteors.final.damage", 200, 10, 0,
                    10000, false, "", List.of("<gray>Опасный радиус — до 2 диаметров."));
            m.number(43, Material.SCULK, "<dark_red>Финал: радиус порчи", "meteors.final.sculk-cover-radius", 100,
                    10, 0, 200, true, "", List.of("<gray>Насколько далеко волна покроет скалком."));
            m.toggle(44, "<dark_red>Финал: вспышка", "meteors.final.flash", true, List.of("<gray>Белый экран у всех."));
            m.back(49, () -> main(mm));
        });
    }

    // ================================================================
    //  Размеры
    // ================================================================

    static Menu tiers(MenuManager mm) {
        return new Menu(mm, "<gold>☄ Размеры и сила", 6, false, m -> {
            Material[] icons = {Material.COBBLESTONE, Material.IRON_ORE, Material.DIAMOND_ORE};
            double[][] d = {
                    // dmin dmax dmg danger crR crD ore shake book sculkEnd
                    {2, 3, 24, 2, 1.5, 0.7, 0.10, 2, 0.08, 0.06},
                    {4, 6, 45, 2, 1.35, 0.6, 0.14, 5, 0.2, 0.3},
                    {7, 10, 90, 2, 1.2, 0.55, 0.18, 9, 0.4, 0.65}};
            for (int i = 0; i < 3; i++) {
                MeteorTier tier = MeteorTier.STAGES[i];
                String p = "meteors.tiers." + tier.id + ".";
                int row = 9 * i;
                double[] v = d[i];
                m.number(row, icons[i], "<white>" + cap(tier.title) + ": мин. диаметр", p + "diameter-min", v[0], 1, 1,
                        30, true, "", List.of());
                m.number(row + 1, icons[i], "<white>" + cap(tier.title) + ": макс. диаметр", p + "diameter-max", v[1], 1,
                        1, 30, true, "", List.of());
                m.number(row + 2, Material.IRON_SWORD, "<red>Урон в центре", p + "damage", v[2], 5, 0, 10000, false,
                        "", List.of("<gray>Слабеет с расстоянием."));
                m.number(row + 3, Material.TARGET, "<red>Опасный радиус", p + "danger-radius-mult", v[3], 0.1, 0, 2,
                        false, " × диаметр", List.of("<gray>Не больше 2 диаметров."));
                m.number(row + 4, Material.BOWL, "<yellow>Радиус кратера", p + "crater-radius-mult", v[4], 0.1, 0, 5,
                        false, " × диаметр", List.of());
                m.number(row + 5, Material.IRON_SHOVEL, "<yellow>Глубина кратера", p + "crater-depth-mult", v[5], 0.1,
                        0, 3, false, " × диаметр", List.of());
                m.number(row + 6, Material.RAW_GOLD, "<gold>Руда", p + "ore-density", v[6], 0.02, 0, 1, false, "",
                        List.of("<gray>Доля руды в породе метеорита."));
                m.number(row + 7, Material.SLIME_BALL, "<yellow>Тряска", p + "shake", v[7], 0.5, 0, 60, false, "°",
                        List.of("<gray>Сила тряски камеры."));
                m.number(row + 8, Material.SCULK, "<dark_aqua>Скалк к концу этапа", p + "sculk-end", v[9], 0.05, 0, 1,
                        false, "", List.of("<gray>Доля скалка в метеоритах", "<gray>в конце своего этапа."));
                m.number(36 + i * 2, Material.WRITTEN_BOOK, "<white>" + cap(tier.title) + ": шанс книги", p + "book-chance",
                        v[8], 0.02, 0, 1, false, "", List.of("<gray>Шанс сундука с подсказкой внутри."));
            }
            m.back(49, () -> main(mm));
        });
    }

    // ================================================================
    //  Места
    // ================================================================

    static Menu places(MenuManager mm) {
        return new Menu(mm, "<gold>☄ Места падения", 4, false, m -> {
            m.number(10, Material.PLAYER_HEAD, "<yellow>Возле игроков", "meteors.locations.near-players", 30, 5, 0,
                    1000, false, "", List.of("<gray>Вес (доля) этого варианта."));
            m.number(11, Material.FILLED_MAP, "<yellow>По всей карте", "meteors.locations.whole-map", 10, 5, 0, 1000,
                    false, "", List.of("<gray>Вес. Внутри границы мира."));
            m.number(12, Material.LODESTONE, "<yellow>Вокруг центра", "meteors.locations.around-center", 60, 5, 0,
                    1000, false, "", List.of("<gray>Вес."));
            m.number(14, Material.COMPASS, "<yellow>Радиус вокруг центра", "meteors.locations.center-radius", 250, 25,
                    0, 30000, true, "", List.of());
            m.number(15, Material.LEAD, "<yellow>Мин. от игрока", "meteors.locations.near-player-min", 15, 5, 0, 1000,
                    true, "", List.of());
            m.number(16, Material.LEAD, "<yellow>Макс. от игрока", "meteors.locations.near-player-max", 90, 5, 1, 2000,
                    true, "", List.of());
            m.number(22, Material.BARRIER, "<yellow>Отступ от границы", "meteors.locations.map-margin", 64, 8, 0,
                    1000, true, "", List.of("<gray>Для падений по всей карте."));
            m.back(31, () -> main(mm));
        });
    }

    // ================================================================
    //  Порча подробно
    // ================================================================

    static Menu corruption(MenuManager mm) {
        return new Menu(mm, "<dark_aqua>☣ Порча: подробно", 5, false, m -> {
            m.number(10, Material.SCULK_VEIN, "<aqua>Скорость", "spread.speed", 20, 5, 0, 100000, false, " бл/с", List.of());
            m.number(11, Material.LADDER, "<aqua>Вертикаль", "spread.vertical-factor", 0.1, 0.05, 0, 1, false, "", List.of());
            m.number(12, Material.MAP, "<aqua>Макс. радиус", "spread.max-radius", 0, 50, 0, 30000000, true, "", List.of());
            m.number(13, Material.REDSTONE, "<aqua>Лимит мс за тик", "spread.max-ms-per-tick", 4, 0.5, 0.5, 45, false,
                    " мс", List.of());
            m.number(14, Material.GRASS_BLOCK, "<aqua>Чанков одновременно", "spread.max-loaded-chunks", 36, 4, 1, 1000,
                    true, "", List.of("<gray>Сколько чанков порча держит загруженными."));
            m.toggle(15, "<aqua>Частицы и звуки роста", "spread.effects", true, List.of());
            m.toggle(16, "<aqua>Пауза без игроков", "spread.pause-when-empty", false, List.of());
            m.number(17, Material.SCULK_CATALYST, "<aqua>Поглощение за тик", "spread.absorb-per-tick", 150, 25, 0,
                    5000, true, " бл", List.of("<gray>Как быстро живая порча забирает себе",
                            "<gray>скалк метеорита и взрывных зелий.", "<gray>150 за тик = до 3000 блоков в секунду."));

            m.toggle(19, "<red>Дебаффы", "debuffs.enabled", true, List.of());
            m.toggle(20, "<red>Надпись над хотбаром", "debuffs.actionbar", true, List.of());
            m.toggle(21, "<red>Урон мобам", "debuffs.mobs.enabled", true, List.of("<gray>Мобы на порче тоже страдают."));
            m.number(22, Material.ROTTEN_FLESH, "<red>Урон мобам в секунду", "debuffs.mobs.damage-per-second", 1, 0.5,
                    0, 100, false, " HP", List.of());
            m.toggle(23, "<red>Щадить питомцев", "debuffs.mobs.spare-tamed", false,
                    List.of("<gray>Вкл: приручённые и именованные", "<gray>мобы не получают урон."));
            m.number(24, Material.BELL, "<red>Объявлять каждые", "announce.milestone-step", 25000, 5000, 0,
                    100000000, true, " бл", List.of("<gray>0 = не объявлять."));

            m.number(28, Material.HONEYCOMB_BLOCK, "<aqua>Радиус очищенного блока", "purified-block.radius", 2, 1, 0,
                    16, true, "", List.of());
            m.number(29, Material.POTION, "<aqua>Иммунитет от зелья", "potions.cleansing.immunity-seconds", 20, 5, 0,
                    3600, true, " с", List.of());
            m.number(30, Material.SPLASH_POTION, "<aqua>Радиус взрывного очищения", "potions.cleansing.splash-radius",
                    4, 1, 1, 16, true, "", List.of());
            m.number(31, Material.SPLASH_POTION, "<dark_aqua>Радиус взрывной порчи", "potions.corruption.splash-radius",
                    3, 1, 1, 16, true, "", List.of());
            m.toggle(32, "<dark_aqua>Крикуны зовут Хранителя", "epicenter.shriekers-can-summon", false,
                    List.of("<gray>Действует на новый эпицентр."));
            m.back(40, () -> main(mm));
        });
    }

    // ================================================================
    //  Броня
    // ================================================================

    static Menu armor(MenuManager mm) {
        return new Menu(mm, "<aqua>Очищенная броня", 4, false, m -> {
            m.number(10, Material.LEATHER_BOOTS, "<aqua>Блоков на 1 прочности", "purified-armor.wear-blocks-per-point",
                    2, 0.5, 0, 100, false, "", List.of("<gray>Сколько блоков по порче можно пройти,",
                            "<gray>пока каждый кусок теряет 1 прочности.", "<gray>«Прочность» замедляет износ."));
            m.number(11, Material.CLOCK, "<aqua>Износ стоя", "purified-armor.idle-wear-seconds", 10, 1, 0, 3600, true,
                    " с", List.of("<gray>Раз в столько секунд стоя на порче", "<gray>броня теряет 1 прочности. 0 = нет."));
            m.number(12, Material.WITHER_ROSE, "<aqua>Урон порчи в секунду", "purified-armor.damage-per-second", 0.5,
                    0.25, 0, 100, false, " HP", List.of("<gray>При неполной броне: × 25% за каждый", "<gray>недостающий кусок."));
            m.number(13, Material.SPIDER_EYE, "<aqua>Эффекты с доли", "purified-armor.effects-from-share", 0.5, 0.25, 0,
                    1, false, "", List.of("<gray>0.5 = темнота и замедление, когда", "<gray>не хватает 2 кусков и больше."));
            m.toggle(14, "<aqua>Частицы", "purified-armor.particles", true, List.of());
            m.back(31, () -> main(mm));
        });
    }

    // ================================================================
    //  Предметы
    // ================================================================

    static Menu items(MenuManager mm) {
        return new Menu(mm, "<white>Предметы", 3, false, m -> {
            CItem[] list = CItem.values();
            int[] slots = {1, 2, 3, 4, 5, 10, 11, 12, 13};
            for (int i = 0; i < list.length && i < slots.length; i++) {
                CItem type = list[i];
                m.button(slots[i], () -> Menu.decorate(m.plugin().items().create(type, 1),
                        List.of("", "<yellow>Нажмите, чтобы взять", type == CItem.PURIFIED_BLOCK
                                ? "<dark_gray>Shift — стак" : "")), (p, c) -> {
                    int amount = c.isShiftClick() && type == CItem.PURIFIED_BLOCK ? 64 : 1;
                    give(p, m.plugin().items().create(type, amount));
                });
            }
            Material[] books = {Material.BOOK, Material.WRITABLE_BOOK, Material.WRITTEN_BOOK};
            for (int i = 0; i < 3; i++) {
                MeteorTier tier = MeteorTier.STAGES[i];
                m.action(15 + i, books[i], "<white>Книга-подсказка (" + tier.title + ")", List.of(
                        "<gray>Случайная книга из конфига."), (p, c) -> {
                    ItemStack book = m.plugin().meteors().makeBook(tier);
                    if (book != null) {
                        give(p, book);
                    }
                });
            }
            m.back(22, () -> main(mm));
        });
    }

    private static void give(Player p, ItemStack item) {
        p.getInventory().addItem(item).values().forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
    }

    private static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
