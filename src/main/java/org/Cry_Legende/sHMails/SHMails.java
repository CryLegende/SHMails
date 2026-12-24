package org.Cry_Legende.sHMails;

import org.Cry_Legende.sHMails.commands.AdminMailCommand;
import org.Cry_Legende.sHMails.commands.MailCommand;
import org.Cry_Legende.sHMails.dialog.Forms;
import org.Cry_Legende.sHMails.dialog.MailDialogs;
import org.Cry_Legende.sHMails.listeners.InventoryClickListener;
import org.Cry_Legende.sHMails.listeners.PlayerChatListener;
import org.Cry_Legende.sHMails.listeners.PlayerJoinListener;
import org.Cry_Legende.sHMails.manager.ConfigManager;
import org.Cry_Legende.sHMails.manager.DatabaseManager;
import org.Cry_Legende.sHMails.manager.GUIManager;
import org.Cry_Legende.sHMails.manager.MailManager;
import org.Cry_Legende.socle.DialogBlindness;
import org.Cry_Legende.socle.FichierConfig;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.stream.Collectors;

public class SHMails extends JavaPlugin {

    private static SHMails instance;
    private ConfigManager configManager;
    /** config.yml lu par FichierConfig (rendu par getConfig()). */
    private volatile YamlConfiguration settings;
    private MailManager mailManager;
    private GUIManager guiManager;
    private DatabaseManager databaseManager;
    // null si l'API des dialogues est absente du serveur (tout passe par le chat)
    private Forms forms;
    private MailDialogs mailDialogs;
    // Cécité du joueur tant qu'un dialogue du plugin est affiché
    private DialogBlindness blindness;
    /** Admins qui espionnent les mails ; concurrent : un départ peut l'écrire depuis un fil de monde. */
    private final Set<UUID> mailSpies = ConcurrentHashMap.newKeySet();
    /** Fil principal du serveur ; sur DivineMC, Bukkit.isPrimaryThread() répond aussi vrai sur les fils de monde. */
    private Thread mainThread;

    /**
     * Joueurs dont la prochaine ligne de chat est attendue (client sans fenêtres), avec ce qu'on en fera. Retirée d'un seul
     * coup : une ligne n'est traitée qu'une fois.
     */
    public final Map<UUID, Consumer<String>> chatPrompts = new ConcurrentHashMap<>();

    private File spiesFile;
    private FileConfiguration spiesConfig;


    private Runnable retirerPapi;

    @Override
    public void onEnable() {
        instance = this;
        mainThread = Thread.currentThread();
        declarePermissions();

        if (!getDataFolder().exists()) {
            getDataFolder().mkdirs();
        }
        File dataFolderForYaml = new File(getDataFolder(), "data");
        if (!dataFolderForYaml.exists()) {
            dataFolderForYaml.mkdirs();
        }

        this.configManager = new ConfigManager(this);
        blindness = new DialogBlindness(this, getConfig().getBoolean("dialogues.aveugler-pendant-dialogues", true));
        loadSpies(); // Charger les spies avant tout

        if (configManager.isYamlStorage()) {
            new File(getDataFolder(), "data").mkdirs();
            getLogger().info("Mails gardés dans des fichiers YAML (storage_type).");
        } else {
            this.databaseManager = new DatabaseManager(getDataFolder());
            try {
                DatabaseManager.Opened opened = this.databaseManager.initializeDatabase();
                if (!opened.addedColumns().isEmpty()) {
                    getLogger().info("shmails.db mise à jour, " + opened.mails() + " mail(s) gardé(s). Colonnes ajoutées : "
                        + String.join(", ", opened.addedColumns()) + ".");
                }
            } catch (SQLException e) {
                // Jamais de repli sur les fichiers : les boîtes s'ouvriraient vides, et les mails du jour n'en reviendraient pas
                getLogger().log(Level.SEVERE, "shmails.db ne s'ouvre pas : aucun mail ne se lit ni ne s'envoie d'ici là. "
                    + "Chaque demande réessaie, rien n'est perdu.", e);
            }
        }

        this.mailManager = new MailManager(this);
        this.guiManager = new GUIManager(this);

        registerListeners();
        registerCommands();
        // Archives trop anciennes : une minute après le démarrage, puis toutes les heures
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, mailManager::purgeArchives, 20L * 60, 20L * 3600);
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            retirerPapi = LienPapi.enregistrer(this);
        }

    }

    @Override
    public void onDisable() {
        if (retirerPapi != null) {
            retirerPapi.run();
        }
        if (forms != null) {
            forms.shutdown();
        }
        if (blindness != null) {
            blindness.shutdown();
        }
        saveSpies();
        if (mailManager != null) {
            mailManager.stop(); // écritures déjà demandées terminées avant de rendre la main
        }
        chatPrompts.clear();
    }

    /**
     * Permissions de plugin.yml : un chargement à chaud ne les enregistre pas, et shmails.use / shmails.send seraient
     * alors refusées aux joueurs. Sans effet au démarrage normal du serveur.
     */
    private void declarePermissions() {
        PluginManager manager = getServer().getPluginManager();
        for (Permission permission : getPluginMeta().getPermissions()) {
            if (manager.getPermission(permission.getName()) == null) manager.addPermission(permission);
        }
    }

    /** Lance la tâche sur le fil principal : tout de suite si on y est déjà (pas sur un fil de monde), sinon au tick suivant. */
    public void onMain(Runnable task) {
        if (Thread.currentThread() == mainThread) {
            task.run();
        } else if (isEnabled()) {
            Bukkit.getScheduler().runTask(this, task);
        }
    }

    private void registerCommands() {
        MailCommand mailCommandExecutor = new MailCommand(this);
        getCommand("mail").setExecutor(mailCommandExecutor);
        getCommand("mail").setTabCompleter(mailCommandExecutor);

        // /shmails : racine d'administration ; sans droit admin, elle se comporte comme /mail
        AdminMailCommand adminMailCommandExecutor = new AdminMailCommand(this, mailCommandExecutor);
        getCommand("shmails").setExecutor(adminMailCommandExecutor);
        getCommand("shmails").setTabCompleter(adminMailCommandExecutor);
    }

    /**
     * Relit config.yml et messages.yml, reprend date_format et réapplique tout ce qui est lu à l'usage (messages,
     * sons, menu, dialogues, limites). Si un fichier est invalide, rien n'est appliqué : l'ancienne configuration
     * reste en place et l'expéditeur reçoit le fichier et l'erreur. Ne touche ni aux mails, ni à spies.yml, ni à la
     * base ; storage_type demande un redémarrage.
     *
     * @return vrai si tout a été rechargé
     */
    public boolean reload(CommandSender sender) {
        saveDefaultConfig();
        YamlConfiguration newMessages = new YamlConfiguration();
        YamlConfiguration newConfig = new YamlConfiguration();
        String current = ConfigManager.MESSAGES_FILE;
        try {
            newMessages.load(new File(getDataFolder(), ConfigManager.MESSAGES_FILE));
            current = "config.yml";
            newConfig.load(new File(getDataFolder(), "config.yml"));
            try {
                new SimpleDateFormat(newConfig.getString("date_format", "dd/MM/yyyy 'à' HH:mm"));
            } catch (IllegalArgumentException e) {
                throw new InvalidConfigurationException("date_format : " + e.getMessage());
            }
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe("Reload cancelled, " + current + " is invalid: " + e.getMessage());
            String text = String.valueOf(e.getMessage()).strip();
            int end = text.indexOf('\n');
            String error = end < 0 ? text : text.substring(0, end).strip();
            configManager.send(sender, "admin_reload_failed", "%file%", current,
                "%error%", error.length() > 160 ? error.substring(0, 160) + "..." : error);
            return false;
        }
        configManager.reload();
        blindness.setEnabled(getConfig().getBoolean("dialogues.aveugler-pendant-dialogues", true));
        mailManager.reloadDateFormat();
        return true;
    }

    @Override
    public FileConfiguration getConfig() {
        return settings != null ? settings : super.getConfig();
    }

    /** Relit config.yml : les options nouvelles du jar y sont ajoutées, les valeurs du serveur ne changent pas. */
    public FileConfiguration loadSettings() {
        settings = loadYaml("config.yml");
        return settings;
    }

    /**
     * Lit un fichier YAML du dossier du plugin et y ajoute les options nouvelles du jar. Un fichier illisible donne une
     * configuration vide dont les valeurs viennent du jar ; /shmails reload vérifie les fichiers avant d'en arriver là.
     */
    public YamlConfiguration loadYaml(String name, String... contents) {
        try {
            return FichierConfig.charger(this, name, contents);
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().severe(name + " illisible, valeurs du jar utilisées : " + e.getMessage());
            YamlConfiguration empty = new YamlConfiguration();
            InputStream jar = getResource(name);
            if (jar != null) {
                empty.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(jar, StandardCharsets.UTF_8)));
            }
            return empty;
        }
    }

    private void registerListeners() {
        Bukkit.getPluginManager().registerEvents(new PlayerJoinListener(this), this);
        Bukkit.getPluginManager().registerEvents(new InventoryClickListener(this), this);
        Bukkit.getPluginManager().registerEvents(new PlayerChatListener(this), this);
        registerDialogs();
    }

    /**
     * Fenêtres natives (clients 1.21.6 et plus). Si l'API des dialogues n'existe pas sur ce serveur, tout passe par le chat :
     * une fenêtre n'est jamais indispensable.
     */
    private void registerDialogs() {
        try {
            Forms created = new Forms(this);
            Bukkit.getPluginManager().registerEvents(created, this);
            forms = created;
        } catch (RuntimeException | LinkageError e) {
            forms = null;
            getLogger().log(Level.WARNING, "API des dialogues indisponible : saisie par le chat uniquement.", e);
        }
        mailDialogs = new MailDialogs(this, forms);
    }

    public void loadSpies() {
        spiesFile = new File(getDataFolder(), "spies.yml");
        if (!spiesFile.exists()) {
            try {
                spiesFile.createNewFile();
            } catch (IOException e) {
                getLogger().severe("Could not create spies.yml: " + e.getMessage());
                return;
            }
        }
        spiesConfig = YamlConfiguration.loadConfiguration(spiesFile);
        List<String> spyUuidsAsStrings = spiesConfig.getStringList("spying-admins");
        mailSpies.clear();
        for (String uuidStr : spyUuidsAsStrings) {
            try {
                mailSpies.add(UUID.fromString(uuidStr));
            } catch (IllegalArgumentException e) {
                getLogger().warning("Invalid UUID found in spies.yml: " + uuidStr);
            }
        }
    }

    public void saveSpies() {
        if (spiesConfig == null || spiesFile == null) {
            return;
        }
        List<String> spyUuidsAsStrings = mailSpies.stream()
            .map(UUID::toString)
            .collect(Collectors.toList());
        spiesConfig.set("spying-admins", spyUuidsAsStrings);
        try {
            spiesConfig.save(spiesFile);
        } catch (IOException e) {
            getLogger().severe("Could not save spies.yml: " + e.getMessage());
        }
    }

    public static SHMails getInstance() {
        return instance;
    }

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public MailManager getMailManager() {
        return mailManager;
    }

    public GUIManager getGuiManager() {
        return guiManager;
    }

    public DatabaseManager getDatabaseManager() {
        return databaseManager;
    }

    public MailDialogs getMailDialogs() {
        return mailDialogs;
    }

    /**
     * Affichage et fermeture des dialogues, avec la cécité du joueur pendant qu'ils sont à l'écran.
     */
    public DialogBlindness getBlindness() {
        return blindness;
    }

    public Set<UUID> getMailSpies() {
        return mailSpies;
    }

    public void addSpy(UUID uuid) {
        mailSpies.add(uuid);
        saveSpies();
    }

    public void removeSpy(UUID uuid) {
        mailSpies.remove(uuid);
        saveSpies();
    }

    public boolean isSpying(UUID uuid) {
        return mailSpies.contains(uuid);
    }
}
