package org.Cry_Legende.sHLogs;

import org.Cry_Legende.sHLogs.api.SHLogsAPI;
import org.Cry_Legende.socle.Couleurs;
import org.Cry_Legende.socle.FichierConfig;
import org.Cry_Legende.socle.Socle;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

public class SHLogs extends JavaPlugin {

    private static final String CONFIG_FILE = "config.yml";
    private static final String MESSAGES_FILE = "messages.yml";

    private LogWriter writer;
    private volatile YamlConfiguration settings;
    private volatile YamlConfiguration messages;

    @Override
    public void onEnable() {
        Socle.demarrer(this);
        settings = readAtStartup(CONFIG_FILE);
        messages = readAtStartup(MESSAGES_FILE);

        writer = new LogWriter(this);
        SHLogsAPI.bind(writer);

        ShLogsCommand command = new ShLogsCommand(this);
        PluginCommand shlogs = getCommand("shlogs");
        shlogs.setExecutor(command);
        shlogs.setTabCompleter(command);
        getServer().getPluginManager().registerEvents(command, this);
    }

    @Override
    public void onDisable() {
        SHLogsAPI.bind(null);
        if (writer != null) {
            writer.stop(settings.getLong("shutdown-timeout-seconds", 5L));
        }
    }

    /**
     * Relit config.yml et messages.yml, en y ajoutant les options nouvelles du jar. Un fichier au YAML invalide est
     * refusé avant toute application : l'ancienne configuration reste en mémoire et l'expéditeur reçoit le nom du
     * fichier et l'erreur. Les fichiers de logs ne sont jamais touchés.
     *
     * @return vrai si tout a été rechargé
     */
    boolean reload(CommandSender sender) {
        YamlConfiguration newSettings = parse(sender, CONFIG_FILE);
        if (newSettings == null) {
            return false;
        }
        YamlConfiguration newMessages = parse(sender, MESSAGES_FILE);
        if (newMessages == null) {
            return false;
        }
        settings = newSettings;
        messages = newMessages;
        writer.configure(newSettings);
        return true;
    }

    /** Lit un fichier du plugin sans rien appliquer ; en cas d'erreur, prévient l'expéditeur et renvoie null. */
    private YamlConfiguration parse(CommandSender sender, String name) {
        try {
            return FichierConfig.charger(this, name);
        } catch (IOException | InvalidConfigurationException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            getLogger().severe("Rechargement annulé, " + name + " est invalide : " + cause.getMessage());
            sender.sendMessage(message("reload-failed").replace("%file%", name).replace("%error%", firstLine(cause)));
            return null;
        }
    }

    /** Au démarrage, un fichier illisible n'empêche pas le plugin de tourner : les valeurs du jar s'appliquent. */
    private YamlConfiguration readAtStartup(String name) {
        try {
            return FichierConfig.charger(this, name);
        } catch (IOException | InvalidConfigurationException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            getLogger().severe(name + " est invalide, les valeurs du jar s'appliquent : " + cause.getMessage());
            YamlConfiguration fallback = new YamlConfiguration();
            try (Reader defaults = new InputStreamReader(getResource(name), StandardCharsets.UTF_8)) {
                fallback.setDefaults(YamlConfiguration.loadConfiguration(defaults));
            } catch (IOException | RuntimeException ignored) {
                // jar illisible : chaque option garde la valeur écrite dans le code
            }
            return fallback;
        }
    }

    private static String firstLine(Throwable e) {
        String text = String.valueOf(e.getMessage()).strip();
        int end = text.indexOf('\n');
        String line = end < 0 ? text : text.substring(0, end).strip();
        return line.length() > 160 ? line.substring(0, 160) + "..." : line;
    }

    LogWriter writer() {
        return writer;
    }

    /** config.yml du serveur, complété par les valeurs du jar. */
    YamlConfiguration settings() {
        return settings;
    }

    String message(String key) {
        String text = messages.getString(key);
        return Couleurs.codes(text == null ? key : text);
    }
}
