package org.Cry_Legende.sHMails.manager;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.Cry_Legende.socle.Couleurs;
import org.Cry_Legende.socle.FichierConfig;
import org.Cry_Legende.socle.NomsJeu;
import org.Cry_Legende.sHMails.SHMails;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class ConfigManager {

    public static final String MESSAGES_FILE = "messages.yml";

    private static final LegacyComponentSerializer SECTION = LegacyComponentSerializer.legacySection();
    /** « [/mail] » dans un message : la commande devient cliquable, sans ses crochets. */
    private static final Pattern COMMAND = Pattern.compile("\\[(/[^\\[\\]]+)]");

    private static final String CONFIG_FILE = "config.yml";
    private static final String DEFAULT_DATE_FORMAT = "dd/MM/yyyy 'à' HH:mm";
    private static final String BAD_DATE_FORMAT = "date_format n'est pas un format de date (exemple : \"" + DEFAULT_DATE_FORMAT + "\")";

    private final SHMails plugin;
    // Remplacés d'un bloc à chaque chargement
    private volatile FileConfiguration config;
    private volatile FileConfiguration messages;

    /** Démarrage : un fichier illisible est remplacé par celui du jar, et la console dit pourquoi. */
    public ConfigManager(SHMails plugin) {
        this.plugin = plugin;
        try {
            this.config = read(CONFIG_FILE);
        } catch (Refused e) {
            plugin.getLogger().severe(e.getMessage() + " (valeurs du jar utilisées)");
            this.config = jar(CONFIG_FILE);
        }
        if (!isDateFormat(config)) {
            plugin.getLogger().severe(CONFIG_FILE + " : " + BAD_DATE_FORMAT + ", format habituel utilisé.");
            config.set("date_format", DEFAULT_DATE_FORMAT);
        }
        try {
            this.messages = read(MESSAGES_FILE);
        } catch (Refused e) {
            plugin.getLogger().severe(e.getMessage() + " (textes du jar utilisés)");
            this.messages = jar(MESSAGES_FILE);
        }
    }

    /** Un fichier que le rechargement refuse, et pourquoi. */
    public static final class Refused extends Exception {

        private final String file;
        private final String detail;

        private Refused(String file, Exception cause) {
            super(cause instanceof InvalidConfigurationException ? cause.getMessage() : cause.toString(), cause);
            this.file = file;
            // La cause d'une erreur du socle dit la même chose sans le nom du fichier
            this.detail = cause.getCause() instanceof InvalidConfigurationException named ? named.getMessage() : getMessage();
        }

        public String file() {
            return file;
        }

        public String detail() {
            return detail;
        }
    }

    /** Relit config.yml et messages.yml. L'un des deux est invalide : rien ne change. */
    public void reload() throws Refused {
        FileConfiguration newConfig = read(CONFIG_FILE);
        if (!isDateFormat(newConfig)) {
            throw new Refused(CONFIG_FILE, new InvalidConfigurationException(BAD_DATE_FORMAT));
        }
        FileConfiguration newMessages = read(MESSAGES_FILE);
        this.config = newConfig;
        this.messages = newMessages;
    }

    /** Lit un fichier du dossier du plugin ; les options nouvelles du jar y sont ajoutées, les valeurs du serveur restent. */
    private FileConfiguration read(String file) throws Refused {
        try {
            return FichierConfig.charger(plugin, file);
        } catch (IOException | InvalidConfigurationException e) {
            throw new Refused(file, e);
        }
    }

    private static boolean isDateFormat(FileConfiguration config) {
        try {
            new SimpleDateFormat(config.getString("date_format", DEFAULT_DATE_FORMAT));
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private FileConfiguration jar(String file) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(plugin.getResource(file), StandardCharsets.UTF_8));
    }

    public FileConfiguration settings() {
        return config;
    }

    // ------------------------------------------------------------------ textes

    /** Un chemin « gui.* » se lit dans config.yml, tout le reste dans messages.yml (avec ou sans « messages. »). */
    private String rawText(String path) {
        if (path.startsWith("gui.")) {
            return config.getString(path);
        }
        return messages.getString(path.startsWith("messages.") ? path.substring("messages.".length()) : path);
    }

    private static String fill(String text, String... replacements) {
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            text = text.replace(replacements[i], replacements[i + 1] == null ? "?" : replacements[i + 1]);
        }
        return text;
    }

    public String getPrefix() {
        return Couleurs.codes(config.getString("plugin_prefix", ""));
    }

    /** Message de chat de messages.yml, avec le préfixe du plugin et ses couleurs. */
    public String getMessage(String path, String... replacements) {
        String message = messages.getString(path);
        if (message == null) {
            plugin.getLogger().warning("messages.yml : il manque « " + path + " ».");
            message = "&cTexte manquant : " + path;
        }
        return getPrefix() + Couleurs.codes(fill(message, replacements));
    }

    /** Envoie un message de messages.yml ; chaque [/commande] y devient cliquable. Un message vide n'est pas envoyé. */
    public void send(CommandSender to, String path, String... replacements) {
        String text = getMessage(path, replacements);
        if (!text.isEmpty()) {
            to.sendMessage(clickable(text));
        }
    }

    private Component clickable(String text) {
        Component message = SECTION.deserialize(text);
        if (text.indexOf("[/") < 0) {
            return message;
        }
        return message.replaceText(TextReplacementConfig.builder().match(COMMAND).replacement((match, part) -> {
            String command = match.group(1);
            return part.content(command).clickEvent(ClickEvent.runCommand(command))
                .hoverEvent(HoverEvent.showText(SECTION.deserialize(getRawMessage("command_hover", "%command%", command))));
        }).build());
    }

    /** Texte de messages.yml, ou de config.yml pour un chemin « gui.* », avec ses couleurs et sans préfixe. */
    public String getRawMessage(String path, String... replacements) {
        String message = rawText(path);
        if (message == null) {
            plugin.getLogger().warning("Texte introuvable dans " + (path.startsWith("gui.") ? CONFIG_FILE : MESSAGES_FILE) + " : " + path);
            message = "&cTexte manquant : " + path;
        }
        return Couleurs.codes(fill(message, replacements));
    }

    public List<String> getFormattedLore(String path, String... replacements) {
        List<String> lore = config.getStringList(path);
        if (lore.isEmpty()) {
            plugin.getLogger().warning("config.yml : la description « " + path + " » est vide ou absente.");
        }
        return lore.stream().map(line -> fill(Couleurs.codes(line), replacements)).collect(Collectors.toCollection(ArrayList::new));
    }

    /** Un nombre et son mot, au singulier ou au pluriel (« 1 mail », « 3 mails ») : words.&lt;mot&gt; de messages.yml. */
    public String count(String word, long number) {
        return getRawMessage("words." + word + (number > 1 ? ".many" : ".one"), "%number%", String.valueOf(number));
    }

    /** Une attente en secondes, ou en minutes au-delà d'une minute, arrondie au-dessus (« 4 secondes », « 12 minutes »). */
    public String duration(long millis) {
        long seconds = Math.max(1, (millis + 999) / 1000);
        return seconds < 60 ? count("second", seconds) : count("minute", (seconds + 59) / 60);
    }

    // ------------------------------------------------------------------ réglages

    /** Un joueur rendu muet par LiteBans ne peut envoyer aucun mail. */
    public boolean isMutedSendersBlocked() {
        return config.getBoolean("block_muted_senders", true);
    }

    public int getMaxMailsPerPlayer() {
        return config.getInt("max_mails_per_player", 30);
    }

    /** Jours pendant lesquels un mail archivé est gardé, 1 au moins. */
    public int getArchiveDays() {
        return Math.max(1, config.getInt("archive_days"));
    }

    public int getSendCooldownSeconds() {
        return config.getInt("send_cooldown_seconds");
    }

    public int getMaxSendsPerHour() {
        return config.getInt("max_sends_per_hour");
    }

    public int getMaxSubjectLength() {
        return Math.max(1, config.getInt("max_subject_length"));
    }

    public int getLoginNotificationDelayTicks() {
        return config.getInt("login_notification_delay_ticks", 60);
    }

    /** Au moins 1 : une valeur nulle ou négative ferait boucler le découpage des lignes. */
    public int getMaxMessageLineLength() {
        return Math.max(1, config.getInt("max_message_line_length", 35));
    }

    public String getDateFormat() {
        return config.getString("date_format", DEFAULT_DATE_FORMAT);
    }

    /** Mails dans des fichiers (storage_type: yaml) et non dans shmails.db. */
    public boolean isYamlStorage() {
        String type = config.getString("storage_type", "sqlite").trim();
        if (!type.equalsIgnoreCase("yaml") && !type.equalsIgnoreCase("sqlite")) {
            plugin.getLogger().warning("config.yml, storage_type : « " + type + " » inconnu (sqlite ou yaml), sqlite utilisé.");
        }
        return type.equalsIgnoreCase("yaml");
    }

    /** Temps laissé pour répondre à une fenêtre, ou écrire dans le chat ce qu'elle aurait demandé. */
    public long getPromptMillis() {
        return Math.max(10L, config.getLong("dialogues.expiration-secondes", 300L)) * 1000L;
    }

    public boolean isReportEnabled() {
        return config.getBoolean("signalement.actif");
    }

    public int getReportCooldownSeconds() {
        return config.getInt("signalement.delai-secondes");
    }

    public List<String> getReportCommands() {
        return config.getStringList("signalement.commandes");
    }

    /** Commande lancée par le membre du staff qui clique sur un mail signalé, vide pour aucune. */
    public String getReportClickCommand() {
        String command = config.getString("signalement.commande-clic");
        return command == null ? "" : command;
    }

    /** Mot tapé qui annule un mail en cours (reply_cancel_words, majuscules ignorées). */
    public boolean isReplyCancelWord(String text) {
        return isOneOf("reply_cancel_words", text);
    }

    /** Mot tapé dans le chat qui confirme un signalement (confirm_words, majuscules ignorées). */
    public boolean isConfirmWord(String text) {
        return isOneOf("confirm_words", text);
    }

    private boolean isOneOf(String path, String text) {
        return config.getStringList(path).stream().anyMatch(word -> word.trim().equalsIgnoreCase(text));
    }

    public void playSound(Player player, String soundKey) {
        String soundString = config.getString("sounds." + soundKey);
        if (player == null || !player.isOnline() || soundString == null || soundString.isBlank() || soundString.trim().equalsIgnoreCase("none")) {
            return;
        }
        try {
            String[] parts = soundString.split(";");
            Sound sound = NomsJeu.son(parts[0], plugin.getLogger(), "config.yml, sounds." + soundKey);
            if (sound == null) return;
            float volume = (parts.length > 1) ? Float.parseFloat(parts[1]) : 1.0f;
            float pitch = (parts.length > 2) ? Float.parseFloat(parts[2]) : 1.0f;
            player.playSound(player.getLocation(), sound, volume, pitch);
        } catch (NumberFormatException e) {
            plugin.getLogger().warning("config.yml, sounds." + soundKey + " : volume ou hauteur illisible « " + soundString + " » (NOM;volume;hauteur).");
        }
    }

    // ------------------------------------------------------------------ menus

    public int getGuiSize() {
        return config.getInt("gui.size", 54);
    }

    /** Case d'un bouton, ou -1 s'il est éteint (enabled: false) ou n'a pas de case dans le menu. */
    public int getSlot(String itemPath) {
        if (config.isSet(itemPath + ".enabled") && !config.getBoolean(itemPath + ".enabled")) {
            return -1;
        }
        int slot = config.getInt(itemPath + ".slot");
        return slot < getGuiSize() ? slot : -1;
    }

    /** Matière d'un item de menu ; un nom inconnu est signalé et remplacé par du papier. */
    public Material getMaterial(String path) {
        Material material = NomsJeu.materiau(config.getString(path), plugin.getLogger(), "config.yml, " + path);
        // Un bloc qui ne se tient pas en main (eau, feu) ferait échouer l'ouverture du menu
        return material == null || !material.isItem() ? Material.PAPER : material;
    }

    /** Cases d'une liste de config.yml, « 11-15,20-24 », sans celles qui dépassent du menu. */
    public List<Integer> getSlots(String path) {
        List<Integer> slots = new ArrayList<>();
        String slotsString = config.getString(path);
        if (slotsString == null || slotsString.isEmpty()) return slots;
        for (String part : slotsString.split(",")) {
            String[] range = part.trim().split("-");
            try {
                int start = Integer.parseInt(range[0].trim());
                int end = Integer.parseInt(range[range.length - 1].trim());
                for (int slot = start; slot <= end && slot < getGuiSize(); slot++) {
                    slots.add(slot);
                }
            } catch (NumberFormatException e) {
                plugin.getLogger().warning("config.yml, " + path + " : cases illisibles « " + part + " » (exemple : 11-15,20-24).");
            }
        }
        return slots;
    }

    public boolean isFillerEnabled() {
        return config.getBoolean("gui.filler_item.enabled", true);
    }
}
