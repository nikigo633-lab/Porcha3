package me.corruption.command;

import me.corruption.CorruptionPlugin;
import me.corruption.Settings;
import me.corruption.core.CorruptionManager;
import me.corruption.item.CItem;
import me.corruption.meteor.MeteorTier;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.command.CommandExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** /porcha — управление ивентом для админов. */
public final class CorruptionCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBS = List.of(
            "start", "stop", "schedule", "speed", "vertical", "surge", "radius", "center", "status",
            "cleanse", "infect", "give", "debuffs", "announce", "bossbar", "tp", "reset", "reload", "help",
            "menu", "meteors", "meteor");
    private static final Pattern TIME = Pattern.compile("(\\d+)\\s*([hmsчмс]?)");

    private final CorruptionPlugin plugin;
    private final CorruptionManager manager;

    public CorruptionCommand(CorruptionPlugin plugin) {
        this.plugin = plugin;
        this.manager = plugin.manager();
    }

    private Settings s() {
        return plugin.settings();
    }

    private void send(CommandSender sender, String miniMessage) {
        sender.sendMessage(Settings.mm(s().raw("prefix") + miniMessage));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("corruption.admin")) {
            sender.sendMessage(s().prefixed("no-permission"));
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            help(sender, label);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "start" -> manager.start(sender);
            case "stop", "pause" -> manager.stop(sender);
            case "schedule" -> schedule(sender, args);
            case "speed" -> number(sender, args, "spread.speed", "Скорость", " бл/с", 0, 100000);
            case "vertical" -> number(sender, args, "spread.vertical-factor", "Множитель вертикали", "", 0, 1);
            case "radius" -> number(sender, args, "spread.max-radius", "Максимальный радиус", " (0 = без ограничений)", 0, 30000000);
            case "surge" -> surge(sender, args);
            case "center" -> center(sender, args);
            case "status" -> {
                send(sender, "<white>Статус порчи:");
                for (String line : manager.statusLines()) {
                    sender.sendMessage(Settings.mm("  " + line));
                }
                for (String line : plugin.meteors().statusLines()) {
                    sender.sendMessage(Settings.mm("  " + line));
                }
            }
            case "menu", "gui" -> {
                if (sender instanceof Player player) {
                    plugin.menus().openMain(player);
                } else {
                    send(sender, "<red>Меню доступно только игрокам.");
                }
            }
            case "meteors" -> meteors(sender, args, label);
            case "meteor" -> testMeteor(sender, args);
            case "cleanse" -> areaCommand(sender, args, true);
            case "infect" -> areaCommand(sender, args, false);
            case "give" -> give(sender, args);
            case "debuffs" -> toggle(sender, args, "debuffs.enabled", "Дебаффы на порче");
            case "announce" -> toggle(sender, args, "announce.enabled", "Объявления в чат");
            case "bossbar" -> {
                if (sender instanceof Player player) {
                    manager.toggleBossbar(player);
                    send(sender, "<gray>Боссбар переключён.");
                }
            }
            case "tp" -> {
                if (sender instanceof Player player && manager.isInitialized()) {
                    player.teleport(manager.epicenterLocation());
                } else {
                    send(sender, "<red>Эпицентр ещё не создан.");
                }
            }
            case "reset" -> {
                if (args.length >= 2 && args[1].equalsIgnoreCase("confirm")) {
                    manager.reset(sender);
                } else {
                    send(sender, "<red>Это удалит всю порчу и вернёт исходные блоки (включая эпицентр). "
                            + "Очищенные блоки игроков останутся. Для подтверждения: <white>/" + label + " reset confirm");
                }
            }
            case "reload" -> {
                plugin.reloadSettings();
                send(sender, "<green>Конфиг перезагружен.");
            }
            default -> help(sender, label);
        }
        return true;
    }

    private void help(CommandSender sender, String label) {
        String l = "/" + label;
        send(sender, "<white>Команды:");
        String[][] lines = {
                {"menu", "меню со всеми настройками"},
                {"start", "запустить ивент (сначала метеоритный дождь) или продолжить"},
                {"stop", "остановить распространение"},
                {"schedule <время>|cancel", "запуск по таймеру, например 30m, 1h30m"},
                {"speed [блоков/сек]", "скорость распространения"},
                {"vertical [0-1]", "насколько медленнее вверх/вниз (0.1 = в 10 раз)"},
                {"surge <множитель> <время>", "временный всплеск скорости"},
                {"radius [число]", "максимальный радиус порчи (0 = без предела)"},
                {"center [x z]", "центр эпицентра (до первого запуска)"},
                {"status", "статистика"},
                {"cleanse <радиус>", "очистить порчу вокруг себя (и эпицентр)"},
                {"infect <радиус>", "создать новый очаг вокруг себя"},
                {"give <игрок> <предмет> [кол-во]", "выдать зелья или очищенный блок"},
                {"debuffs on|off", "дебаффы на порче"},
                {"announce on|off", "объявления в чат"},
                {"bossbar", "показать/скрыть боссбар для себя"},
                {"tp", "телепорт к эпицентру"},
                {"reset confirm", "полностью убрать порчу и вернуть мир"},
                {"meteors start|pause|resume|next|final|skip", "управление метеоритным дождём"},
                {"meteor <small|medium|large>", "тестовый метеорит туда, куда вы смотрите"},
                {"reload", "перечитать config.yml"},
        };
        for (String[] line : lines) {
            sender.sendMessage(Settings.mm("  <aqua>" + l + " " + line[0] + " <dark_gray>— <gray>" + line[1]));
        }
    }

    private void meteors(CommandSender sender, String[] args, String label) {
        if (args.length < 2) {
            for (String line : plugin.meteors().statusLines()) {
                sender.sendMessage(Settings.mm("  " + line));
            }
            send(sender, "<gray>/" + label + " meteors start|pause|resume|next|final|skip");
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "start" -> manager.start(sender);
            case "pause", "stop" -> plugin.meteors().pause(sender);
            case "resume" -> plugin.meteors().resume(sender);
            case "next" -> plugin.meteors().nextStage(sender);
            case "final" -> plugin.meteors().startFinal(sender);
            case "skip" -> {
                if (manager.isInitialized() || manager.isBuilding()) {
                    send(sender, "<yellow>Эпицентр уже создан.");
                    return;
                }
                plugin.meteors().skip();
                manager.awaken(sender);
            }
            default -> send(sender, "<red>Варианты: start, pause, resume, next, final, skip");
        }
    }

    private void testMeteor(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            send(sender, "<red>Только для игроков.");
            return;
        }
        MeteorTier tier = args.length >= 2 ? MeteorTier.byId(args[1]) : MeteorTier.SMALL;
        if (tier == null || tier == MeteorTier.FINAL) {
            send(sender, "<red>Размер: small, medium или large. Последний метеорит: /porcha meteors final");
            return;
        }
        if (!player.getWorld().equals(plugin.world())) {
            send(sender, "<red>Метеориты падают только в мире " + plugin.world().getName() + ".");
            return;
        }
        Block block = player.getTargetBlockExact(200);
        Location at = block != null ? block.getLocation()
                : player.getLocation().add(player.getLocation().getDirection().setY(0).normalize().multiply(40));
        if (plugin.meteors().launch(tier, at, true)) {
            send(sender, "<green>Метеорит (" + tier.title + ") летит в " + at.getBlockX() + " " + at.getBlockZ() + ".");
        }
    }

    private void schedule(CommandSender sender, String[] args) {
        if (args.length < 2) {
            send(sender, "<red>Укажите время: /porcha schedule 30m  или  /porcha schedule cancel");
            return;
        }
        if (args[1].equalsIgnoreCase("cancel")) {
            manager.cancelSchedule();
            send(sender, "<green>Запуск по таймеру отменён.");
            return;
        }
        long seconds = parseTime(String.join("", Arrays.copyOfRange(args, 1, args.length)));
        if (seconds <= 0) {
            send(sender, "<red>Не понял время. Примеры: 90, 45s, 10m, 1h30m.");
            return;
        }
        manager.schedule(seconds);
        send(sender, "<green>Порча запустится через " + CorruptionManager.formatTime(seconds) + ".");
    }

    private void number(CommandSender sender, String[] args, String path, String name, String unit,
                        double min, double max) {
        if (args.length < 2) {
            send(sender, "<gray>" + name + ": <white>" + CorruptionManager.trim(plugin.getConfig().getDouble(path)) + unit);
            return;
        }
        double value;
        try {
            value = Double.parseDouble(args[1].replace(',', '.'));
        } catch (NumberFormatException ex) {
            send(sender, "<red>Нужно число.");
            return;
        }
        if (value < min || value > max) {
            send(sender, "<red>Значение должно быть от " + CorruptionManager.trim(min) + " до " + CorruptionManager.trim(max) + ".");
            return;
        }
        Object stored = path.equals("spread.max-radius") ? (Object) (int) value : (Object) value;
        plugin.setConfigValue(path, stored);
        send(sender, "<green>" + name + ": <white>" + CorruptionManager.trim(value) + unit);
    }

    private void surge(CommandSender sender, String[] args) {
        if (args.length < 3) {
            send(sender, "<red>Пример: /porcha surge 3 5m  (в 3 раза быстрее на 5 минут)");
            return;
        }
        double mult;
        try {
            mult = Double.parseDouble(args[1].replace(',', '.'));
        } catch (NumberFormatException ex) {
            send(sender, "<red>Множитель должен быть числом.");
            return;
        }
        long seconds = parseTime(args[2]);
        if (mult <= 0 || seconds <= 0) {
            send(sender, "<red>Пример: /porcha surge 3 5m");
            return;
        }
        manager.surge(mult, seconds);
        send(sender, "<green>Всплеск x" + CorruptionManager.trim(mult) + " на " + CorruptionManager.formatTime(seconds) + ".");
    }

    private void center(CommandSender sender, String[] args) {
        if (manager.isInitialized() || manager.isBuilding()) {
            send(sender, "<red>Эпицентр уже создан. Сменить центр можно только после /porcha reset confirm.");
            return;
        }
        int x;
        int z;
        if (args.length >= 3) {
            try {
                x = Integer.parseInt(args[1]);
                z = Integer.parseInt(args[2]);
            } catch (NumberFormatException ex) {
                send(sender, "<red>Пример: /porcha center 0 0");
                return;
            }
        } else if (sender instanceof Player player) {
            x = player.getLocation().getBlockX();
            z = player.getLocation().getBlockZ();
        } else {
            send(sender, "<red>Пример: /porcha center 0 0");
            return;
        }
        plugin.setConfigValue("center.x", x);
        plugin.setConfigValue("center.z", z);
        send(sender, "<green>Центр эпицентра: <white>" + x + " " + z);
    }

    private void areaCommand(CommandSender sender, String[] args, boolean cleanse) {
        if (!(sender instanceof Player player)) {
            send(sender, "<red>Только для игроков.");
            return;
        }
        if (!player.getWorld().equals(plugin.world())) {
            send(sender, "<red>Порча работает только в мире " + plugin.world().getName() + ".");
            return;
        }
        int r = 5;
        if (args.length >= 2) {
            try {
                r = Math.max(1, Math.min(32, Integer.parseInt(args[1])));
            } catch (NumberFormatException ex) {
                send(sender, "<red>Радиус должен быть числом (1–32).");
                return;
            }
        }
        if (cleanse) {
            int n = manager.cleanse(player.getLocation(), r, false, true, true);
            send(sender, "<green>Очищено блоков: <white>" + n);
        } else {
            int n = manager.infectAround(player.getLocation(), r);
            send(sender, "<green>Заражено блоков: <white>" + n
                    + (manager.isInitialized() ? "" : " <yellow>(порча ещё не запущена, расти начнёт после /porcha start)"));
        }
    }

    private void give(CommandSender sender, String[] args) {
        if (args.length < 3) {
            send(sender, "<red>Пример: /porcha give Ник cleansing_splash 4");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            send(sender, "<red>Игрок не найден.");
            return;
        }
        CItem type = CItem.byId(args[2]);
        if (type == null) {
            List<String> ids = new ArrayList<>();
            for (CItem item : CItem.values()) {
                ids.add(item.id);
            }
            send(sender, "<red>Предметы: " + String.join(", ", ids));
            return;
        }
        int amount = 1;
        if (args.length >= 4) {
            try {
                amount = Math.max(1, Math.min(64, Integer.parseInt(args[3])));
            } catch (NumberFormatException ignored) {
                // по умолчанию 1
            }
        }
        // Зелья не складываются в стопку, поэтому выдаём по одному.
        boolean stackable = type == CItem.PURIFIED_BLOCK;
        // Броня тоже не складывается — выдаётся по одной, как зелья.
        if (stackable) {
            target.getInventory().addItem(plugin.items().create(type, amount))
                    .values().forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
        } else {
            for (int i = 0; i < amount; i++) {
                ItemStack item = plugin.items().create(type, 1);
                target.getInventory().addItem(item)
                        .values().forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
            }
        }
        send(sender, "<green>Выдано " + target.getName() + ": " + type.id + " x" + amount);
    }

    private void toggle(CommandSender sender, String[] args, String path, String name) {
        boolean value;
        if (args.length >= 2) {
            value = args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("вкл") || args[1].equalsIgnoreCase("true");
        } else {
            value = !plugin.getConfig().getBoolean(path);
        }
        plugin.setConfigValue(path, value);
        send(sender, "<green>" + name + ": <white>" + (value ? "вкл" : "выкл"));
    }

    static long parseTime(String text) {
        text = text.toLowerCase(Locale.ROOT).trim();
        Matcher m = TIME.matcher(text);
        long total = 0;
        boolean found = false;
        int end = 0;
        while (m.find()) {
            if (m.start() != end) {
                return -1;
            }
            end = m.end();
            found = true;
            long n = Long.parseLong(m.group(1));
            String unit = m.group(2);
            switch (unit) {
                case "h", "ч" -> total += n * 3600;
                case "m", "м" -> total += n * 60;
                default -> total += n;
            }
        }
        return found && end == text.length() ? total : -1;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("corruption.admin")) {
            return List.of();
        }
        if (args.length == 1) {
            return filter(SUBS, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            return switch (sub) {
                case "schedule" -> filter(List.of("30s", "5m", "30m", "1h", "cancel"), args[1]);
                case "speed" -> filter(List.of("5", "10", "20", "50", "100"), args[1]);
                case "vertical" -> filter(List.of("0.05", "0.1", "0.25", "0.5", "1"), args[1]);
                case "surge" -> filter(List.of("2", "3", "5", "10"), args[1]);
                case "radius" -> filter(List.of("0", "100", "250", "500", "1000"), args[1]);
                case "cleanse", "infect" -> filter(List.of("3", "5", "10", "16"), args[1]);
                case "debuffs", "announce" -> filter(List.of("on", "off"), args[1]);
                case "reset" -> filter(List.of("confirm"), args[1]);
                case "give" -> null; // ники игроков
                case "meteors" -> filter(List.of("start", "pause", "resume", "next", "final", "skip"), args[1]);
                case "meteor" -> filter(List.of("small", "medium", "large"), args[1]);
                default -> List.of();
            };
        }
        if (args.length == 3) {
            if (sub.equals("give")) {
                List<String> ids = new ArrayList<>();
                for (CItem item : CItem.values()) {
                    ids.add(item.id);
                }
                return filter(ids, args[2]);
            }
            if (sub.equals("surge")) {
                return filter(List.of("1m", "5m", "10m", "30m"), args[2]);
            }
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        List<String> out = new ArrayList<>();
        for (String o : options) {
            if (o.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))) {
                out.add(o);
            }
        }
        return out;
    }
}
