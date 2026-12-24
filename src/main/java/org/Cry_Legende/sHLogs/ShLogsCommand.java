package org.Cry_Legende.sHLogs;

import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * /shlogs <dossier> <fichier> <message>, pour les plugins qui n'ont que des commandes, et les sous-commandes
 * d'administration reload, list, tail et search.
 */
final class ShLogsCommand implements CommandExecutor, TabCompleter, Listener {

    private static final String PERMISSION_USE = "shlogs.use";
    private static final String PERMISSION_RELOAD = "shlogs.admin.reload";
    private static final String PERMISSION_LIST = "shlogs.admin.list";
    private static final String PERMISSION_TAIL = "shlogs.admin.tail";
    private static final String PERMISSION_SEARCH = "shlogs.admin.search";
    /** Un pseudo Java ou Bedrock (point devant). */
    private static final Pattern SEARCH_NAME = Pattern.compile("\\.?[A-Za-z0-9_]{2,16}");
    private static final Pattern PAGE_ARGUMENT = Pattern.compile("p\\d{1,6}");

    private static final int DEFAULT_TAIL_LINES = 10;
    private static final int DEFAULT_TAIL_MAX = 20;
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private final SHLogs plugin;
    /** Une recherche lit tous les journaux du mois : une seule à la fois. */
    private final AtomicBoolean searching = new AtomicBoolean();

    ShLogsCommand(SHLogs plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission(PERMISSION_RELOAD)) {
                sender.sendMessage(plugin.message("no-permission"));
                return true;
            }
            if (plugin.reload(sender)) {
                sender.sendMessage(plugin.message("reloaded"));
            }
            return true;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("list")) {
            if (!sender.hasPermission(PERMISSION_LIST)) {
                sender.sendMessage(plugin.message("no-permission"));
            } else if (args.length > 2) {
                sendUsage(sender);
            } else {
                list(sender, args.length == 2 ? args[1] : null);
            }
            return true;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("tail")) {
            if (!sender.hasPermission(PERMISSION_TAIL)) {
                sender.sendMessage(plugin.message("no-permission"));
            } else if (args.length < 3 || args.length > 6) {
                sendUsage(sender);
            } else {
                tail(sender, args[1], args[2], Arrays.copyOfRange(args, 3, args.length));
            }
            return true;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("search")) {
            if (!sender.hasPermission(PERMISSION_SEARCH)) {
                sender.sendMessage(plugin.message("no-permission"));
            } else if (args.length < 2) {
                sendUsage(sender);
            } else {
                search(sender, args[1], Arrays.copyOfRange(args, 2, args.length));
            }
            return true;
        }

        if (!sender.hasPermission(PERMISSION_USE)) {
            // Un expéditeur qui n'a que des droits d'administration reçoit l'usage de ce qu'il peut faire
            sendUsage(sender);
            return true;
        }
        if (args.length < 3) {
            sendUsage(sender);
            return true;
        }
        if (!LogWriter.isValidName(args[0]) || !LogWriter.isValidName(args[1])) {
            sender.sendMessage(plugin.message("invalid-name"));
            return true;
        }

        String message = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
        if (!plugin.writer().add(args[0], args[1], message)) {
            sender.sendMessage(plugin.message("not-written"));
            return true;
        }
        // La console reçoit une ligne par action : seul un joueur a besoin de cette confirmation
        if (sender instanceof Player) {
            sender.sendMessage(plugin.message("line-added").replace("%file%", args[0] + "/" + args[1]));
        }
        return true;
    }

    /** Une seule ligne d'usage, limitée à ce que l'expéditeur a le droit d'utiliser. */
    private void sendUsage(CommandSender sender) {
        List<String> forms = new ArrayList<>();
        if (sender.hasPermission(PERMISSION_USE)) {
            forms.add(plugin.message("usage-forms.write"));
        }
        if (sender.hasPermission(PERMISSION_RELOAD)) {
            forms.add(plugin.message("usage-forms.reload"));
        }
        if (sender.hasPermission(PERMISSION_LIST)) {
            forms.add(plugin.message("usage-forms.list"));
        }
        if (sender.hasPermission(PERMISSION_TAIL)) {
            forms.add(plugin.message("usage-forms.tail"));
        }
        if (sender.hasPermission(PERMISSION_SEARCH)) {
            forms.add(plugin.message("usage-forms.search"));
        }
        if (forms.isEmpty()) {
            sender.sendMessage(plugin.message("no-permission"));
            return;
        }
        sender.sendMessage(plugin.message("usage-list").replace("%subcommands%",
                String.join(plugin.message("usage-forms.separator"), forms)));
    }

    /** /shlogs list [dossier] : dossiers de logs, ou fichiers du mois en cours d'un dossier. */
    private void list(CommandSender sender, String folder) {
        if (folder != null && !LogWriter.isValidName(folder)) {
            sender.sendMessage(plugin.message("invalid-name"));
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<String> lines = new ArrayList<>();
            if (folder == null) {
                File[] folders = plugin.getDataFolder().listFiles(File::isDirectory);
                List<String> names = new ArrayList<>();
                if (folders != null) {
                    for (File entry : folders) {
                        names.add(entry.getName());
                    }
                }
                Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
                if (names.isEmpty()) {
                    lines.add(plugin.message("list-empty"));
                } else {
                    lines.add(plugin.message("list-folders").replace("%count%", String.valueOf(names.size()))
                            .replace("%names%", String.join(", ", names)));
                }
            } else {
                String month = plugin.writer().currentMonthName();
                List<String> files = filesOfMonth(folder);
                if (files.isEmpty()) {
                    lines.add(plugin.message("list-folder-empty").replace("%folder%", folder).replace("%month%", month));
                } else {
                    lines.add(plugin.message("list-files").replace("%folder%", folder).replace("%month%", month)
                            .replace("%count%", String.valueOf(files.size())));
                    lines.addAll(files);
                }
            }
            Bukkit.getScheduler().runTask(plugin, () -> lines.forEach(sender::sendMessage));
        });
    }

    /** Lignes « fichier (taille) » du dossier du mois en cours, triées par nom. */
    private List<String> filesOfMonth(String folder) {
        List<String> lines = new ArrayList<>();
        String extension = "." + plugin.writer().extension();
        try (Stream<Path> entries = Files.list(plugin.writer().currentMonthFolder(folder))) {
            entries.filter(Files::isRegularFile)
                    .sorted((a, b) -> a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString()))
                    .forEach(path -> {
                        String name = path.getFileName().toString();
                        if (name.endsWith(extension)) {
                            name = name.substring(0, name.length() - extension.length());
                        }
                        try {
                            lines.add(plugin.message("list-file-line").replace("%file%", name)
                                    .replace("%size%", size(Files.size(path), plugin)));
                        } catch (IOException ignored) {
                            // fichier supprimé entre-temps : il n'apparaît pas
                        }
                    });
        } catch (IOException | RuntimeException e) {
            // dossier absent pour ce mois : liste vide
        }
        return lines;
    }

    private static String size(long bytes, SHLogs plugin) {
        if (bytes < 1024) {
            return bytes + " " + plugin.message("size-units.bytes");
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f", bytes / 1024.0) + " " + plugin.message("size-units.kib");
        }
        return String.format(Locale.ROOT, "%.1f", bytes / (1024.0 * 1024.0)) + " " + plugin.message("size-units.mib");
    }

    /** Le mois tapé, tel que ses dossiers sont nommés ; null si ce n'en est pas un (il ne sert alors jamais de chemin). */
    static String month(DateTimeFormatter format, String typed) {
        try {
            String read = format.format(YearMonth.parse(typed, format));
            return read.equals(typed) && LogWriter.isValidName(typed) ? typed : null;
        } catch (DateTimeException e) {
            return null;
        }
    }

    private String month(String typed) {
        return month(plugin.writer().monthFormat(), typed);
    }

    /**
     * /shlogs tail <dossier> <fichier> [lignes] [mois] [p<page>] : les dernières lignes d'un mois, page par page vers le
     * début du fichier.
     */
    private void tail(CommandSender sender, String folder, String file, String[] options) {
        if (!LogWriter.isValidName(folder) || !LogWriter.isValidName(file)) {
            sender.sendMessage(plugin.message("invalid-name"));
            return;
        }
        int max = Math.max(1, plugin.settings().getInt("tail-max-lines", DEFAULT_TAIL_MAX));
        int wanted = plugin.settings().getInt("tail-default-lines", DEFAULT_TAIL_LINES);
        String month = plugin.writer().currentMonthName();
        int page = 1;
        for (String option : options) {
            if (PAGE_ARGUMENT.matcher(option).matches()) {
                page = Math.max(1, Integer.parseInt(option.substring(1)));
            } else if (month(option) != null) {
                month = option;
            } else {
                try {
                    wanted = Integer.parseInt(option);
                } catch (NumberFormatException e) {
                    sendUsage(sender);
                    return;
                }
            }
        }
        int count = Math.max(1, Math.min(wanted, max));
        String shown = folder + "/" + file;
        String chosen = month;
        int number = page;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<Component> lines = new ArrayList<>();
            Path path = plugin.getDataFolder().toPath().resolve(folder).resolve(chosen)
                    .resolve(file + "." + plugin.writer().extension());
            List<String> months = monthsOf(folder, file);
            int here = months.indexOf(chosen);
            String previous = here > 0 ? months.get(here - 1) : here < 0 ? before(months, chosen) : null;
            String next = here >= 0 && here + 1 < months.size() ? months.get(here + 1) : null;
            boolean older = false;
            try {
                if (!Files.isRegularFile(path)) {
                    lines.add(text(plugin.message("tail-not-found").replace("%file%", shown).replace("%month%", chosen)));
                } else {
                    LogReader.Page read = LogReader.fromEnd(path, (long) (number - 1) * count, count);
                    older = read.older();
                    lines.add(text(plugin.message("tail-header").replace("%file%", shown).replace("%month%", chosen)
                            .replace("%page%", String.valueOf(number)).replace("%count%", String.valueOf(read.lines().size()))));
                    for (String line : read.lines()) {
                        lines.add(text(plugin.message("tail-line").replace("%line%", line)));
                    }
                }
            } catch (IOException | RuntimeException e) {
                plugin.getLogger().warning("Lecture de " + path + " impossible : " + e.getMessage());
                lines.add(text(plugin.message("tail-error").replace("%file%", shown)));
            }
            String base = "/shlogs tail " + folder + " " + file + " " + count + " ";
            List<Component> buttons = new ArrayList<>();
            if (older) {
                buttons.add(button("page-older", base + chosen + " p" + (number + 1)));
            }
            if (number > 1) {
                buttons.add(button("page-newer", base + chosen + " p" + (number - 1)));
            }
            if (previous != null) {
                buttons.add(button("month-previous", base + previous).replaceText(c -> c.matchLiteral("%month%")
                        .replacement(previous)));
            }
            if (next != null) {
                buttons.add(button("month-next", base + next).replaceText(c -> c.matchLiteral("%month%").replacement(next)));
            }
            if (!buttons.isEmpty() && sender instanceof Player) {
                lines.add(Component.join(JoinConfiguration.separator(Component.space()), buttons));
            }
            Bukkit.getScheduler().runTask(plugin, () -> lines.forEach(sender::sendMessage));
        });
    }

    /** Les mois où ce fichier existe, du plus ancien au plus récent. */
    private List<String> monthsOf(String folder, String file) {
        File[] months = plugin.getDataFolder().toPath().resolve(folder).toFile().listFiles(File::isDirectory);
        List<String> names = new ArrayList<>();
        if (months != null) {
            for (File entry : months) {
                if (month(entry.getName()) != null
                        && new File(entry, file + "." + plugin.writer().extension()).isFile()) {
                    names.add(entry.getName());
                }
            }
        }
        Collections.sort(names);
        return names;
    }

    private static String before(List<String> months, String month) {
        String found = null;
        for (String name : months) {
            if (name.compareTo(month) < 0) {
                found = name;
            }
        }
        return found;
    }

    /**
     * /shlogs search <pseudo> [mois] [p<page>] [mot] : toutes les lignes du mois qui citent ce pseudo, tous dossiers
     * réunis, par date ; la page 1 est la plus récente.
     */
    private void search(CommandSender sender, String name, String[] options) {
        if (!SEARCH_NAME.matcher(name).matches()) {
            sender.sendMessage(plugin.message("search-invalid-name"));
            return;
        }
        String month = plugin.writer().currentMonthName();
        int page = 1;
        List<String> words = new ArrayList<>();
        for (String option : options) {
            if (PAGE_ARGUMENT.matcher(option).matches()) {
                page = Math.max(1, Integer.parseInt(option.substring(1)));
            } else if (month(option) != null) {
                month = option;
            } else {
                words.add(option);
            }
        }
        if (!searching.compareAndSet(false, true)) {
            sender.sendMessage(plugin.message("search-busy"));
            return;
        }
        String word = words.isEmpty() ? null : String.join(" ", words);
        String chosen = month;
        int size = Math.max(1, plugin.settings().getInt("search-page-lines", 20));
        int number = Math.min(page, Math.max(1, plugin.settings().getInt("search-max-pages", 200)));
        long deadline = System.nanoTime() + Math.max(1, plugin.settings().getInt("search-max-seconds", 30)) * 1_000_000_000L;
        sender.sendMessage(plugin.message("search-started").replace("%name%", name).replace("%month%", chosen));
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            List<Component> lines = new ArrayList<>();
            try {
                LogReader.Result result = LogReader.search(plugin.getDataFolder().toPath(), chosen,
                        plugin.writer().extension(), name, word, plugin.writer().lineDateFormat(), number * size,
                        () -> plugin.isEnabled() && System.nanoTime() < deadline);
                lines.addAll(results(sender, result, name, chosen, word, number, size));
            } catch (IOException | RuntimeException e) {
                plugin.getLogger().warning("Recherche dans les logs impossible : " + e);
                lines.add(text(plugin.message("tail-error").replace("%file%", chosen)));
            } finally {
                searching.set(false);
            }
            if (plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, () -> lines.forEach(sender::sendMessage));
            }
        });
    }

    private List<Component> results(CommandSender sender, LogReader.Result result, String name, String month, String word,
                                    int page, int size) {
        List<Component> lines = new ArrayList<>();
        // La page 1 est la fin de la liste
        int end = Math.max(0, result.hits().size() - (page - 1) * size);
        int start = Math.max(0, end - size);
        long pages = Math.max(1, (result.total() + size - 1) / size);
        if (end == 0) {
            lines.add(text(plugin.message(word == null ? "search-empty" : "search-empty-word").replace("%name%", name)
                    .replace("%month%", month).replace("%word%", word == null ? "" : word)));
        } else {
            lines.add(text(plugin.message("search-header").replace("%name%", name).replace("%month%", month)
                    .replace("%total%", String.valueOf(result.total())).replace("%page%", String.valueOf(page))
                    .replace("%pages%", String.valueOf(pages))));
            for (LogReader.Hit hit : result.hits().subList(start, end)) {
                lines.add(text(plugin.message("search-line").replace("%date%", hit.date())
                        .replace("%file%", hit.source()).replace("%line%", hit.text())));
            }
        }
        if (!result.complete()) {
            lines.add(text(plugin.message("search-partial")));
        }
        if (sender instanceof Player) {
            String suffix = word == null ? "" : " " + word;
            String base = "/shlogs search " + name + " ";
            List<Component> buttons = new ArrayList<>();
            if (page < pages && page < plugin.settings().getInt("search-max-pages", 200)) {
                buttons.add(button("page-older", base + month + " p" + (page + 1) + suffix));
            }
            if (page > 1) {
                buttons.add(button("page-newer", base + month + " p" + (page - 1) + suffix));
            }
            String previous = shift(month, -1);
            if (previous != null) {
                buttons.add(button("month-previous", base + previous + suffix)
                        .replaceText(c -> c.matchLiteral("%month%").replacement(previous)));
            }
            String next = shift(month, 1);
            if (next != null && month.compareTo(plugin.writer().currentMonthName()) < 0) {
                buttons.add(button("month-next", base + next + suffix)
                        .replaceText(c -> c.matchLiteral("%month%").replacement(next)));
            }
            if (!buttons.isEmpty()) {
                lines.add(Component.join(JoinConfiguration.separator(Component.space()), buttons));
            }
        }
        return lines;
    }

    private String shift(String month, int months) {
        DateTimeFormatter format = plugin.writer().monthFormat();
        try {
            return format.format(YearMonth.parse(month, format).plusMonths(months));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static Component text(String legacy) {
        return LEGACY.deserialize(legacy);
    }

    /** Un bouton de messages.yml qui relance la commande au clic. */
    private Component button(String key, String command) {
        return text(plugin.message("buttons." + key)).clickEvent(ClickEvent.runCommand(command))
                .hoverEvent(HoverEvent.showText(Component.text(command)));
    }

    /**
     * Les propositions se lisent dans les dossiers des journaux : elles sont préparées ici, sur le fil de la complétion, et le
     * serveur n'appelle alors plus {@link #onTabComplete} sur celui du jeu.
     */
    @EventHandler(ignoreCancelled = true)
    public void onAsyncTab(AsyncTabCompleteEvent event) {
        String[] args = event.isCommand() && !event.isHandled() ? arguments(event.getBuffer()) : null;
        if (args != null) {
            event.setCompletions(complete(event.getSender(), args));
            event.setHandled(true);
        }
    }

    /** Les mots après /shlogs, le dernier étant celui qu'on tape ; null pour une autre commande. */
    static String[] arguments(String buffer) {
        String[] words = (buffer.startsWith("/") ? buffer.substring(1) : buffer).split(" ", -1);
        String label = words[0].toLowerCase(Locale.ROOT);
        return words.length > 1 && (label.equals("shlogs") || label.equals("shlogs:shlogs"))
                ? Arrays.copyOfRange(words, 1, words.length) : null;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return complete(sender, args);
    }

    private List<String> complete(CommandSender sender, String[] args) {
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> completions = new ArrayList<>();
        if (args.length == 1) {
            if (sender.hasPermission(PERMISSION_RELOAD)) {
                completions.add("reload");
            }
            if (sender.hasPermission(PERMISSION_LIST)) {
                completions.add("list");
            }
            if (sender.hasPermission(PERMISSION_TAIL)) {
                completions.add("tail");
            }
            if (sender.hasPermission(PERMISSION_SEARCH)) {
                completions.add("search");
            }
            if (sender.hasPermission(PERMISSION_USE)) {
                completions.addAll(folderNames());
            }
        } else if (args[0].equalsIgnoreCase("search") && sender.hasPermission(PERMISSION_SEARCH)) {
            if (args.length == 2) {
                for (Player online : Bukkit.getOnlinePlayers()) {
                    if (!(sender instanceof Player viewer) || viewer.canSee(online)) {
                        completions.add(online.getName());
                    }
                }
            } else if (args.length == 3) {
                completions.add(plugin.writer().currentMonthName());
                String previous = shift(plugin.writer().currentMonthName(), -1);
                if (previous != null) {
                    completions.add(previous);
                }
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("list") && sender.hasPermission(PERMISSION_LIST)) {
            completions.addAll(folderNames());
        } else if (args[0].equalsIgnoreCase("tail") && sender.hasPermission(PERMISSION_TAIL)) {
            if (args.length == 2) {
                completions.addAll(folderNames());
            } else if (args.length == 3 && LogWriter.isValidName(args[1])) {
                completions.addAll(fileNames(args[1]));
            } else if (args.length == 5 && LogWriter.isValidName(args[1]) && LogWriter.isValidName(args[2])) {
                completions.addAll(monthsOf(args[1], args[2]));
            }
        }
        completions.removeIf(name -> !name.toLowerCase(Locale.ROOT).startsWith(typed));
        Collections.sort(completions);
        return completions;
    }

    private List<String> folderNames() {
        List<String> names = new ArrayList<>();
        File[] folders = plugin.getDataFolder().listFiles(File::isDirectory);
        if (folders != null) {
            for (File folder : folders) {
                names.add(folder.getName());
            }
        }
        return names;
    }

    private List<String> fileNames(String folder) {
        List<String> names = new ArrayList<>();
        String extension = "." + plugin.writer().extension();
        File[] files = plugin.writer().currentMonthFolder(folder).toFile().listFiles(File::isFile);
        if (files != null) {
            for (File file : files) {
                String name = file.getName();
                names.add(name.endsWith(extension) ? name.substring(0, name.length() - extension.length()) : name);
            }
        }
        return names;
    }
}
