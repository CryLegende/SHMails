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
import org.Cry_Legende.sHMails.model.ChatPrompt;
import org.Cry_Legende.socle.DialogBlindness;
import org.Cry_Legende.socle.Socle;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.sql.SQLException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

public class SHMails extends JavaPlugin {

    private ConfigManager configManager;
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
    public final Map<UUID, ChatPrompt> chatPrompts = new ConcurrentHashMap<>();

    private Runnable retirerPapi;

    @Override
    public void onEnable() {
        Socle.demarrer(this);
        mainThread = Thread.currentThread();

        this.configManager = new ConfigManager(this);
        blindness = new DialogBlindness(this, getConfig().getBoolean("dialogues.aveugler-pendant-dialogues", true));
        loadSpies();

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
        if (mailManager != null) {
            mailManager.stop(); // écritures déjà demandées terminées avant de rendre la main
        }
        chatPrompts.clear();
    }

    /** Ce joueur est toujours là, sur cette même connexion : à demander après une attente. */
    public static boolean isHere(Player player) {
        return Bukkit.getPlayer(player.getUniqueId()) == player;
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
        try {
            configManager.reload();
        } catch (ConfigManager.Refused e) {
            getLogger().severe("Rechargement annulé, " + e.file() + " : " + e.detail());
            configManager.send(sender, "admin_reload_failed", "%file%", e.file(), "%error%", e.detail());
            return false;
        }
        blindness.setEnabled(getConfig().getBoolean("dialogues.aveugler-pendant-dialogues", true));
        mailManager.reloadDateFormat();
        return true;
    }

    /** config.yml, avec les valeurs du jar pour ce qui y manque. */
    @Override
    public FileConfiguration getConfig() {
        return configManager.settings();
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

    // Admins qui espionnent les mails : gardés dans spies.yml d'un démarrage à l'autre

    private void loadSpies() {
        File file = new File(getDataFolder(), "spies.yml");
        for (String uuid : YamlConfiguration.loadConfiguration(file).getStringList("spying-admins")) {
            try {
                mailSpies.add(UUID.fromString(uuid));
            } catch (IllegalArgumentException e) {
                getLogger().warning("spies.yml : « " + uuid + " » n'est pas un UUID, ignoré.");
            }
        }
    }

    private void saveSpies() {
        YamlConfiguration spies = new YamlConfiguration();
        spies.set("spying-admins", mailSpies.stream().map(UUID::toString).toList());
        mailManager.later(() -> {
            try {
                spies.save(new File(getDataFolder(), "spies.yml"));
            } catch (IOException e) {
                getLogger().severe("Écriture de spies.yml impossible : " + e.getMessage());
            }
        });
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
