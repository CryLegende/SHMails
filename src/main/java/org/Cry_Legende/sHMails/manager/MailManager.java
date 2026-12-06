package org.Cry_Legende.sHMails.manager;

import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.sHMails.model.Mail;
import org.Cry_Legende.sHMails.network.NetworkMails;
import org.Cry_Legende.sHMails.utils.ChatUtils;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * Boîtes aux lettres : envoi, suppression, chargement.
 * <p>
 * Stockage local (sans SHNetwork) : la mémoire fait foi ({@link MailboxCache}) et n'est modifiée que sur le fil principal ;
 * chaque modification est ensuite écrite par le fil de stockage ({@link StorageThread}), qui fait aussi toutes les
 * lectures, dans l'ordre des demandes. Aucune lecture ni écriture de SQLite ou des fichiers sur le fil principal.
 * <p>
 * Mode réseau : tout passe par {@link NetworkMails}.
 */
public class MailManager {

    /** Découpe aux espaces, sauf à l'intérieur de guillemets (texte qui en contient). */
    private static final Pattern WORD_SPLIT = Pattern.compile(" (?=([^\"]*\"[^\"]*\")*[^\"]*$)");
    /** Droit de /shmails spy, vérifié aussi à chaque ligne d'espionnage. */
    public static final String SPY_PERMISSION = "shmails.admin.spy";

    private final SHMails plugin;
    private final ConfigManager configManager;
    /** Null en stockage YAML (ou si la base SQLite n'a pas pu s'ouvrir). */
    private final DatabaseManager databaseManager;
    private final StorageThread storage;
    private final MailboxCache cache = new MailboxCache();
    // Motif de date_format, relu au reload
    private volatile String datePattern;
    // Format de date gardé d'un menu à l'autre (le créer coûtait un dixième du menu) ; pas partageable entre fils : sous verrou
    private SimpleDateFormat dateFormat;
    private String dateFormatPattern;
    // Non nul seulement avec SHNetwork : les boîtes sont alors dans la base partagée et le cache local n'est pas utilisé
    private volatile NetworkMails network;

    public MailManager(SHMails plugin) {
        this.plugin = plugin;
        this.configManager = plugin.getConfigManager();
        this.databaseManager = plugin.getDatabaseManager();
        this.storage = new StorageThread("SHMails-stockage", plugin.getLogger());
        this.datePattern = configManager.getDateFormat();
    }

    /** Relit date_format de config.yml (rechargement). */
    public void reloadDateFormat() {
        this.datePattern = configManager.getDateFormat();
    }

    public void setNetwork(NetworkMails network) {
        this.network = network;
    }

    /** Arrêt du plugin : termine les lectures et écritures déjà demandées. */
    public void stop() {
        if (!storage.stop(10)) {
            plugin.getLogger().warning("Des écritures de mails n'ont pas pu être terminées à l'arrêt.");
        }
    }

    /**
     * Boîte du joueur en mémoire : vide tant qu'elle n'est pas chargée (voir {@link #loadPlayerDataAsync}), jamais de
     * lecture du stockage sur le fil appelant. Liste à ne modifier que par les méthodes de cette classe.
     */
    public List<Mail> getPlayerMails(UUID playerUUID) {
        NetworkMails net = network;
        if (net != null) {
            return net.mails(playerUUID);
        }
        return cache.get(playerUUID);
    }

    public void sendMail(UUID senderUUID, String senderName, UUID recipientUUID, String messageContent) {
        sendMail(senderUUID, senderName, recipientUUID, messageContent, (Runnable) null);
    }

    /**
     * @param recipientName pseudo exact du destinataire s'il est connu de l'appelant (utilisé en mode réseau pour les
     *                      messages quand ce serveur ne connaît pas le joueur), sinon null
     */
    public void sendMail(UUID senderUUID, String senderName, UUID recipientUUID, String recipientName, String messageContent, Runnable onDelivered) {
        NetworkMails net = network;
        if (net != null) {
            net.send(senderUUID, senderName, recipientUUID, recipientName, messageContent, onDelivered);
            return;
        }
        sendMail(senderUUID, senderName, recipientUUID, messageContent, onDelivered);
    }

    /**
     * La boîte du destinataire est chargée par le fil de stockage si elle n'est pas en mémoire, puis le mail est remis
     * sur le fil principal.
     *
     * @param onDelivered lancé sur le fil principal une fois le mail remis, jamais si la boîte est pleine (peut être null)
     */
    public void sendMail(UUID senderUUID, String senderName, UUID recipientUUID, String messageContent, Runnable onDelivered) {
        NetworkMails net = network;
        if (net != null) {
            net.send(senderUUID, senderName, recipientUUID, null, messageContent, onDelivered);
            return;
        }
        loadPlayerDataAsync(recipientUUID,
            () -> deliver(senderUUID, senderName, recipientUUID, messageContent, onDelivered),
            () -> {
                Player sender = Bukkit.getPlayer(senderUUID);
                if (sender != null && sender.isOnline()) {
                    sender.sendMessage(configManager.getMessage("error_occurred"));
                    configManager.playSound(sender, "action_error");
                }
            });
    }

    /** Fil principal, boîte du destinataire en mémoire. */
    private void deliver(UUID senderUUID, String senderName, UUID recipientUUID, String messageContent, Runnable onDelivered) {
        List<Mail> cachedMails = cache.box(recipientUUID);
        if (cachedMails == null) {
            // jamais vu : la boîte est mise en mémoire juste avant cet appel, sur le même fil
            sendMail(senderUUID, senderName, recipientUUID, messageContent, onDelivered);
            return;
        }
        OfflinePlayer recipientOffline = Bukkit.getOfflinePlayer(recipientUUID);
        String recipientName = recipientOffline.getName();

        int maxMails = configManager.getMaxMailsPerPlayer();
        if (maxMails > 0 && cachedMails.size() >= maxMails) {
            Player senderOnline = Bukkit.getPlayer(senderUUID);
            if (senderOnline != null && senderOnline.isOnline()) {
                senderOnline.sendMessage(configManager.getMessage("recipient_mailbox_full",
                    "%recipient%", recipientName != null ? recipientName : "Joueur Inconnu",
                    "%current%", String.valueOf(cachedMails.size()),
                    "%max%", String.valueOf(maxMails)
                ));
                configManager.playSound(senderOnline, "action_error");
            }
            releaseIfUnused(recipientUUID);
            return;
        }

        Mail mail = new Mail(senderUUID, senderName, recipientUUID, messageContent);
        cachedMails.add(0, mail);
        cachedMails.sort(Comparator.comparingLong(Mail::getTimestamp).reversed());
        cache.changed(recipientUUID);
        if (databaseManager != null) {
            write("Mail de " + senderName + " pour " + recipientUUID + " non enregistré", () -> databaseManager.insertMail(mail));
        } else {
            saveBoxLater(recipientUUID, cachedMails);
        }

        Player recipientOnline = Bukkit.getPlayer(recipientUUID);
        if (recipientOnline != null && recipientOnline.isOnline()) {
            recipientOnline.sendMessage(configManager.getMessage("mail_received_notification", "%sender%", senderName));
            configManager.playSound(recipientOnline, "mail_received");
        }

        if (onDelivered != null) {
            onDelivered.run();
        }

        Player senderOnline = Bukkit.getPlayer(senderUUID);
        if (senderOnline != null && senderOnline.isOnline()) {
            senderOnline.sendMessage(configManager.getMessage("mail_sent", "%recipient%", recipientName != null ? recipientName : "Joueur Inconnu"));
            configManager.playSound(senderOnline, "mail_sent");
        }

        tellSpies(plugin.getMailSpies(), Bukkit::getPlayer,
            spyLine(configManager, senderName, recipientName != null ? recipientName : "Inconnu", messageContent));

        releaseIfUnused(recipientUUID);
    }

    /**
     * Envoie la ligne d'espionnage aux admins qui espionnent, s'ils sont en ligne et ont encore shmails.admin.spy :
     * l'espionnage reste allumé d'une connexion à l'autre, un admin qui a perdu ce droit ne lit plus les mails.
     */
    public static void tellSpies(Iterable<UUID> spies, Function<UUID, Player> players, String line) {
        for (UUID spyUUID : spies) {
            Player spy = players.apply(spyUUID);
            if (spy != null && spy.isOnline() && spy.hasPermission(SPY_PERMISSION)) {
                spy.sendMessage(line);
            }
        }
    }

    /**
     * Ligne d'espionnage d'un mail. Le texte du mail est celui d'un joueur : inséré après les couleurs du format, il
     * s'affiche tel qu'il a été tapé.
     */
    public static String spyLine(ConfigManager config, String sender, String recipient, String message) {
        return config.getRawMessage("admin_spy_format", "%sender%", sender, "%recipient%", recipient)
            .replace("%message%", message);
    }

    /**
     * Retire de la mémoire la boîte d'un joueur hors ligne que plus aucun admin ne consulte (destinataire d'un mail,
     * boîte vue par /shmails view). Toute modification est déjà partie au stockage : rien à sauvegarder.
     */
    public void releaseIfUnused(UUID playerUUID) {
        if (Bukkit.getPlayer(playerUUID) != null) return;
        GUIManager guiManager = plugin.getGuiManager();
        if (guiManager != null && guiManager.isViewedByAdmin(playerUUID)) return;
        NetworkMails net = network;
        if (net != null) {
            net.drop(playerUUID);
            return;
        }
        cache.remove(playerUUID);
    }

    /** Fil principal. */
    public void deleteMail(UUID playerUUID, UUID mailId) {
        NetworkMails net = network;
        if (net != null) {
            net.deleteMail(playerUUID, mailId);
            releaseIfUnused(playerUUID); // réponse remise après le départ de son auteur
            return;
        }
        List<Mail> mails = cache.box(playerUUID);
        if (mails != null) {
            if (mails.removeIf(mail -> mail.getMailId().equals(mailId))) {
                cache.changed(playerUUID);
                if (databaseManager != null) {
                    write("Mail " + mailId + " non supprimé", () -> databaseManager.deleteMail(playerUUID, mailId));
                } else {
                    saveBoxLater(playerUUID, mails);
                }
            }
        } else {
            // Boîte plus en mémoire (son propriétaire est parti en répondant) : supprimé dans le stockage, sans la charger ici
            cache.changed(playerUUID);
            if (databaseManager != null) {
                write("Mail " + mailId + " non supprimé", () -> databaseManager.deleteMail(playerUUID, mailId));
            } else {
                storage.submit(() -> {
                    List<Mail> stored = loadPlayerDataFromFile(playerUUID);
                    if (stored.removeIf(mail -> mail.getMailId().equals(mailId))) {
                        savePlayerDataToFile(playerUUID, stored);
                    }
                });
            }
        }
        releaseIfUnused(playerUUID); // réponse remise après le départ de son auteur
    }

    /** Fil principal. Une boîte hors mémoire (/shmails clear d'un joueur hors ligne) est vidée sans être chargée. */
    public void deleteAllMailsForPlayer(UUID playerUUID) {
        NetworkMails net = network;
        if (net != null) {
            net.clearBox(playerUUID);
            return;
        }
        List<Mail> mails = cache.box(playerUUID);
        if (mails != null && mails.isEmpty()) return;
        if (mails != null) {
            mails.clear();
        }
        cache.changed(playerUUID);
        if (databaseManager != null) {
            write("Boîte de " + playerUUID + " non vidée", () -> databaseManager.deleteAllMailsForPlayer(playerUUID));
        } else {
            storage.submit(() -> {
                if (getPlayerDataFile(playerUUID).exists()) {
                    savePlayerDataToFile(playerUUID, List.of());
                }
            });
        }
    }

    public Mail getMailById(UUID playerUUID, UUID mailId) {
        for (Mail mail : getPlayerMails(playerUUID)) {
            if (mail.getMailId().equals(mailId)) {
                return mail;
            }
        }
        return null;
    }

    public int getMailCount(UUID playerUUID) {
        return getPlayerMails(playerUUID).size();
    }

    public synchronized String formatDate(long timestamp) {
        try {
            String pattern = datePattern;
            if (dateFormat == null || !pattern.equals(dateFormatPattern)) {
                dateFormat = new SimpleDateFormat(pattern);
                dateFormatPattern = pattern;
            }
            return dateFormat.format(new Date(timestamp));
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to format date: " + timestamp + " with format " + configManager.getDateFormat());
            return "Date Error";
        }
    }

    public List<String> formatMessageForLore(String message) {
        if (message == null || message.isEmpty()) {
            List<String> loreLines = new ArrayList<>();
            loreLines.add(ChatUtils.color("&7(Message vide)"));
            return loreLines;
        }
        return wrap(message, configManager.getMaxMessageLineLength());
    }

    /** Coupe le texte d'un mail en lignes d'au plus {@code maxLength} caractères (description de l'item). */
    static List<String> wrap(String message, int maxLength) {
        List<String> loreLines = new ArrayList<>();
        StringBuilder currentLine = new StringBuilder();
        // Sans guillemet, le motif coupe à chaque espace : découpe directe, sans parcourir la fin du texte à chaque espace
        String[] words = message.indexOf('"') < 0 ? message.split(" ") : WORD_SPLIT.split(message);
        for (String word : words) {
            if (currentLine.length() + word.length() + (currentLine.length() > 0 ? 1 : 0) > maxLength) {
                if (currentLine.length() > 0) loreLines.add(currentLine.toString());
                currentLine = new StringBuilder(word);
                while (currentLine.length() > maxLength) {
                    loreLines.add(currentLine.substring(0, maxLength));
                    currentLine = new StringBuilder(currentLine.substring(maxLength));
                }
            } else {
                if (currentLine.length() > 0) {
                    currentLine.append(" ");
                }
                currentLine.append(word);
            }
        }
        if (currentLine.length() > 0) {
            loreLines.add(currentLine.toString());
        }
        return loreLines;
    }

    private List<Mail> loadPlayerDataFromSource(UUID playerUUID) throws SQLException {
        if (databaseManager != null) {
            return databaseManager.loadMailsForPlayer(playerUUID);
        }
        return loadPlayerDataFromFile(playerUUID);
    }

    /**
     * Met la boîte en mémoire (lue par le fil de stockage si elle n'y est pas), puis lance le rappel sur le fil principal.
     * La mémoire fait foi : une boîte déjà chargée n'est jamais relue par-dessus.
     */
    public void loadPlayerDataAsync(UUID playerUUID, Runnable onLoadedCallback) {
        loadPlayerDataAsync(playerUUID, onLoadedCallback, null);
    }

    /**
     * @param onFailedCallback lancé sur le fil principal si la boîte ne peut pas être lue (peut être null)
     */
    public void loadPlayerDataAsync(UUID playerUUID, Runnable onLoadedCallback, Runnable onFailedCallback) {
        NetworkMails net = network;
        if (net != null) {
            net.ensureLoaded(playerUUID, onLoadedCallback != null ? onLoadedCallback : () -> {
            }, onFailedCallback);
            return;
        }
        if (cache.contains(playerUUID)) {
            if (onLoadedCallback != null) onMain(onLoadedCallback);
            return;
        }
        int version = cache.version(playerUUID);
        storage.submit(() -> {
            List<Mail> loaded;
            try {
                loaded = loadPlayerDataFromSource(playerUUID);
            } catch (SQLException | RuntimeException e) {
                plugin.getLogger().log(Level.SEVERE, "Boîte de " + playerUUID + " illisible : " + e.getMessage());
                if (onFailedCallback != null) onMain(onFailedCallback);
                return;
            }
            onMain(() -> {
                if (cache.install(playerUUID, loaded, version) == null) {
                    // écrite pendant la lecture : relue après cette écriture
                    loadPlayerDataAsync(playerUUID, onLoadedCallback, onFailedCallback);
                    return;
                }
                if (onLoadedCallback != null) onLoadedCallback.run();
                releaseIfUnused(playerUUID);
            });
        });
    }

    /** Départ du joueur : sa boîte quitte la mémoire, sauf si un admin la consulte. Peut être appelé d'un fil de monde. */
    public void unloadPlayerData(UUID playerUUID) {
        NetworkMails net = network;
        if (net != null) {
            net.drop(playerUUID);
            return;
        }
        GUIManager guiManager = plugin.getGuiManager();
        if (guiManager != null && guiManager.isViewedByAdmin(playerUUID)) return;
        cache.remove(playerUUID);
    }

    /**
     * Tous les mails du stockage local de ce serveur (SQLite ou fichiers YAML), pour la reprise en base partagée.
     * À appeler hors du fil principal.
     */
    public List<Mail> readAllLocalMails() throws SQLException {
        if (databaseManager != null) {
            return databaseManager.loadAllMails();
        }
        List<Mail> all = new ArrayList<>();
        File[] files = new File(plugin.getDataFolder(), "data").listFiles((dir, name) -> name.endsWith(".yml"));
        if (files != null) {
            for (File file : files) {
                try {
                    UUID owner = UUID.fromString(file.getName().substring(0, file.getName().length() - ".yml".length()));
                    all.addAll(loadPlayerDataFromFile(owner));
                } catch (IllegalArgumentException notAPlayer) {
                    // fichier qui n'est pas une boîte
                }
            }
        }
        return all;
    }

    /** Lance la tâche sur le fil principal : tout de suite si on y est déjà, sinon au tick suivant. */
    private void onMain(Runnable task) {
        if (plugin.isMainThread()) {
            task.run();
        } else if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    private interface SqlWrite {
        void run() throws SQLException;
    }

    /** Écriture SQLite confiée au fil de stockage ; une erreur est notée dans la console avec ce qui a été perdu. */
    private void write(String failure, SqlWrite operation) {
        storage.submit(() -> {
            try {
                operation.run();
            } catch (SQLException e) {
                plugin.getLogger().severe(failure + " : " + e.getMessage());
            }
        });
    }

    /** Stockage YAML : la boîte telle qu'elle est maintenant est écrite par le fil de stockage. */
    private void saveBoxLater(UUID playerUUID, List<Mail> mails) {
        List<Mail> snapshot = List.copyOf(mails);
        storage.submit(() -> savePlayerDataToFile(playerUUID, snapshot));
    }

    private File getPlayerDataFile(UUID playerUUID) {
        return new File(new File(plugin.getDataFolder(), "data"), playerUUID + ".yml");
    }

    private List<Mail> loadPlayerDataFromFile(UUID playerUUID) {
        File playerFile = getPlayerDataFile(playerUUID);
        if (!playerFile.exists()) {
            return new ArrayList<>();
        }
        FileConfiguration playerData = YamlConfiguration.loadConfiguration(playerFile);
        List<Mail> mails = new ArrayList<>();
        ConfigurationSection mailsSection = playerData.getConfigurationSection("mails");
        if (mailsSection != null) {
            for (String key : mailsSection.getKeys(false)) {
                ConfigurationSection mailSection = mailsSection.getConfigurationSection(key);
                if (mailSection != null) {
                    try {
                        UUID mailId = UUID.fromString(key);
                        UUID senderUUID = UUID.fromString(mailSection.getString("senderUUID"));
                        String senderName = mailSection.getString("senderName");
                        String message = mailSection.getString("message");
                        long timestamp = mailSection.getLong("timestamp");
                        mails.add(new Mail(mailId, senderUUID, senderName, playerUUID, message, timestamp));
                    } catch (Exception e) {
                        plugin.getLogger().warning("Failed to load mail entry (ID: " + key + ") for " + playerUUID + " from YAML: " + e.getMessage());
                    }
                }
            }
        }
        mails.sort(Comparator.comparingLong(Mail::getTimestamp).reversed());
        return mails;
    }

    private void savePlayerDataToFile(UUID playerUUID, List<Mail> mails) {
        File playerFile = getPlayerDataFile(playerUUID);
        FileConfiguration playerData = new YamlConfiguration();
        for (Mail mail : mails) {
            String mailIdStr = mail.getMailId().toString();
            playerData.set("mails." + mailIdStr + ".senderUUID", mail.getSenderUUID().toString());
            playerData.set("mails." + mailIdStr + ".senderName", mail.getSenderName());
            playerData.set("mails." + mailIdStr + ".message", mail.getMessage());
            playerData.set("mails." + mailIdStr + ".timestamp", mail.getTimestamp());
        }
        try {
            playerData.save(playerFile);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save YAML mail data for " + playerUUID + ": " + e.getMessage());
        }
    }
}
