package org.Cry_Legende.sHMails;

import org.Cry_Legende.sHMails.commands.AdminMailCommand;
import org.Cry_Legende.sHMails.commands.MailCommand;
import org.Cry_Legende.sHMails.dialog.ReplyDialogListener;
import org.Cry_Legende.sHMails.dialog.ReplyDialogs;
import org.Cry_Legende.sHMails.listeners.InventoryClickListener;
import org.Cry_Legende.sHMails.listeners.PlayerChatListener;
import org.Cry_Legende.sHMails.listeners.PlayerJoinListener;
import org.Cry_Legende.sHMails.manager.ConfigManager;
import org.Cry_Legende.sHMails.manager.DatabaseManager;
import org.Cry_Legende.sHMails.manager.GUIManager;
import org.Cry_Legende.sHMails.manager.MailManager;
import org.Cry_Legende.sHMails.model.PendingChatReply;
import org.Cry_Legende.sHMails.network.MailDatabase;
import org.Cry_Legende.sHMails.network.NetworkLink;
import org.Cry_Legende.sHMails.network.NetworkMails;
import org.Cry_Legende.sHMails.network.ShNetworkLink;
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
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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
    // null si l'API des dialogues est absente du serveur (réponse par chat uniquement)
    private ReplyDialogs replyDialogs;
    // Cécité du joueur tant qu'un dialogue du plugin est affiché
    private DialogBlindness blindness;
    /** Admins qui espionnent les mails ; concurrent : un départ peut l'écrire depuis un fil de monde. */
    private final Set<UUID> mailSpies = ConcurrentHashMap.newKeySet();
    // Non nul seulement avec SHNetwork : boîtes et espions sont dans la base partagée
    private NetworkMails network;
    /** Fil principal du serveur ; sur DivineMC, Bukkit.isPrimaryThread() répond aussi vrai sur les fils de monde. */
    private Thread mainThread;

    /** Réponses par le chat en attente, par joueur. */
    public final Map<UUID, PendingChatReply> chatReplies = new ConcurrentHashMap<>();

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
        boolean networkWanted = networkWanted();
        if (!networkWanted) {
            loadSpies(); // Charger les spies avant tout
        }

        if (configManager.getStorageType().equalsIgnoreCase("sqlite")) {
            this.databaseManager = new DatabaseManager(getDataFolder());
            try {
                this.databaseManager.initializeDatabase();
            } catch (SQLException e) {
                getLogger().log(Level.SEVERE, "Failed to initialize SQLite database, YAML storage used instead.", e);
                this.databaseManager = null;
            }
        } else {
            getLogger().info("Using YAML storage for mails.");
        }

        this.mailManager = new MailManager(this);
        this.guiManager = new GUIManager(this);
        if (networkWanted) {
            enableNetwork();
            if (network == null) {
                loadSpies(); // base partagée inutilisable : espions locaux comme sans SHNetwork
            }
        }

        registerCommands();
        registerListeners();
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            retirerPapi = LienPapi.enregistrer(this);
        }

    }

    @Override
    public void onDisable() {
        if (retirerPapi != null) {
            retirerPapi.run();
        }
        if (replyDialogs != null) {
            replyDialogs.shutdown();
        }
        if (blindness != null) {
            blindness.shutdown();
        }
        if (network == null) {
            saveSpies();
        }
        if (mailManager != null) {
            mailManager.stop(); // écritures déjà demandées terminées avant de rendre la main
        }
        if (network != null) {
            network.stop();
        }
        chatReplies.clear();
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

    /** Vrai sur le fil principal du serveur seulement (pas sur un fil de monde). */
    public boolean isMainThread() {
        return Thread.currentThread() == mainThread;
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
     * base ; storage_type et la section reseau demandent un redémarrage.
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
            sender.sendMessage(configManager.getMessage("admin_reload_failed", "%file%", current,
                "%error%", error.length() > 160 ? error.substring(0, 160) + "..." : error));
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
     * Réponse par dialogue natif (1.21.6+). Si l'API des dialogues n'existe pas sur ce serveur, le plugin garde le mode
     * réponse par chat : un dialogue n'est jamais indispensable.
     */
    private void registerDialogs() {
        try {
            ReplyDialogs dialogs = new ReplyDialogs(this);
            Bukkit.getPluginManager().registerEvents(new ReplyDialogListener(this, dialogs), this);
            replyDialogs = dialogs;
        } catch (RuntimeException | LinkageError e) {
            replyDialogs = null;
            getLogger().log(Level.WARNING, "API des dialogues indisponible : réponse par chat uniquement.", e);
        }
    }

    /** Mode réseau voulu : SHNetwork chargé et reseau.actif vrai (par défaut). */
    private boolean networkWanted() {
        return getConfig().getBoolean("reseau.actif", true) && Bukkit.getPluginManager().isPluginEnabled("SHNetwork");
    }

    /**
     * Passe en mode réseau : boîtes et espions dans la base partagée. Les classes qui touchent à SHNetwork ne sont
     * chargées qu'ici : sans lui, le plugin se comporte exactement comme avant.
     */
    private void enableNetwork() {
        MailDatabase db = null;
        try {
            NetworkLink link = ShNetworkLink.open();
            db = new MailDatabase(
                getConfig().getString("reseau.base-de-donnees.url"),
                getConfig().getString("reseau.base-de-donnees.utilisateur"),
                getConfig().getString("reseau.base-de-donnees.mot-de-passe"),
                Math.max(250, getConfig().getInt("reseau.base-de-donnees.delai-ms", 3000)));
            db.createTables();
            Duration wait = Duration.ofSeconds(Math.max(1, getConfig().getInt("reseau.attente-max-secondes", 10)));
            String channel = getConfig().getString("reseau.canal", "shmails").toLowerCase();
            String registry = getConfig().getString("reseau.table-premieres-connexions", "Global.sh_track_firstseen");
            if (!registry.matches("[A-Za-z0-9_.]*")) {
                getLogger().warning("reseau.table-premieres-connexions ignorée (nom de table invalide) : " + registry);
                registry = "";
            }
            NetworkMails net = new NetworkMails(this, db, link, wait, channel, registry);
            mailManager.setNetwork(net);
            net.start();
            network = net;
            getLogger().info("SHNetwork détecté : les mails et les espions sont partagés entre les serveurs (base partagée).");
        } catch (Exception | LinkageError e) {
            mailManager.setNetwork(null);
            if (db != null) {
                db.close();
            }
            getLogger().log(Level.SEVERE, "SHNetwork présent mais inutilisable, mails locaux à ce serveur : " + e);
        }
    }

    /** Mode réseau actif, ou null sur un serveur seul. */
    public NetworkMails getNetwork() {
        return network;
    }

    public void loadSpies() {
        if (network != null) {
            return; // les espions viennent de la base partagée, relus à l'arrivée de chaque admin
        }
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

    /** Espions de spies.yml, pour la reprise en base partagée (mode réseau). */
    public List<UUID> readLocalSpies() {
        List<UUID> spies = new java.util.ArrayList<>();
        File file = new File(getDataFolder(), "spies.yml");
        if (!file.isFile()) {
            return spies;
        }
        for (String uuidStr : YamlConfiguration.loadConfiguration(file).getStringList("spying-admins")) {
            try {
                spies.add(UUID.fromString(uuidStr));
            } catch (IllegalArgumentException e) {
                getLogger().warning("Invalid UUID found in spies.yml: " + uuidStr);
            }
        }
        return spies;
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

    /**
     * Réponse par dialogue, ou null si l'API des dialogues est indisponible.
     */
    public ReplyDialogs getReplyDialogs() {
        return replyDialogs;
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
        if (network != null) {
            network.setSpy(uuid, true);
        } else {
            saveSpies();
        }
    }

    public void removeSpy(UUID uuid) {
        mailSpies.remove(uuid);
        if (network != null) {
            network.setSpy(uuid, false);
        } else {
            saveSpies();
        }
    }

    public boolean isSpying(UUID uuid) {
        return mailSpies.contains(uuid);
    }
}
