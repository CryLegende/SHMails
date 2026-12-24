package org.Cry_Legende.sHMails.manager;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.Cry_Legende.socle.NomsJeu;
import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.sHMails.utils.ChatUtils;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class ConfigManager {

    public static final String MESSAGES_FILE = "messages.yml";

    private static final LegacyComponentSerializer SECTION = LegacyComponentSerializer.legacySection();
    /** « [/mail] » dans un message : la commande devient cliquable, sans ses crochets. */
    private static final Pattern COMMAND = Pattern.compile("\\[(/[^\\[\\]]+)]");

    private final SHMails plugin;
    private volatile FileConfiguration config;
    // Textes de messages.yml, remplacés d'un bloc à chaque chargement
    private volatile FileConfiguration messages = new YamlConfiguration();

    public ConfigManager(SHMails plugin) {
        this.plugin = plugin;
        this.config = plugin.loadSettings();
        loadMessages();
    }

    /**
     * Relit config.yml et messages.yml, déjà validés (rechargement) : un fichier invalide a été refusé avant. Les options
     * nouvelles du jar y sont ajoutées.
     */
    public void reload() {
        this.config = plugin.loadSettings();
        loadMessages();
    }

    private void loadMessages() {
        File file = new File(plugin.getDataFolder(), MESSAGES_FILE);
        if (!file.exists()) {
            plugin.saveResource(MESSAGES_FILE, false);
            migrateMessagesFromConfig(file);
        }
        this.messages = plugin.loadYaml(MESSAGES_FILE);
    }

    /**
     * Premier démarrage après la mise à jour : messages.yml est créé à partir du jar, puis les textes de l'ancienne
     * section messages: de config.yml (ceux du serveur) y sont reportés. Cette section n'est plus lue ensuite.
     */
    private void migrateMessagesFromConfig(File target) {
        File configFile = new File(plugin.getDataFolder(), "config.yml");
        if (!configFile.isFile()) {
            return;
        }
        ConfigurationSection old = YamlConfiguration.loadConfiguration(configFile).getConfigurationSection("messages");
        if (old == null) {
            return;
        }
        YamlConfiguration created = YamlConfiguration.loadConfiguration(target);
        int moved = 0;
        for (String key : old.getKeys(true)) {
            if (!old.isConfigurationSection(key) && created.contains(key) && !created.isConfigurationSection(key)) {
                created.set(key, old.get(key));
                moved++;
            }
        }
        try {
            created.save(target);
            plugin.getLogger().info("messages.yml créé : " + moved + " texte(s) repris de la section messages de config.yml.");
        } catch (IOException e) {
            plugin.getLogger().warning("messages.yml créé sans les textes de config.yml : " + e.getMessage());
        }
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
        return ChatUtils.color(config.getString("plugin_prefix", "&7[&bSHMails&7] "));
    }

    /** Message de chat de messages.yml, avec le préfixe du plugin et ses couleurs. */
    public String getMessage(String path, String... replacements) {
        String message = messages.getString(path);
        if (message == null) {
            plugin.getLogger().warning("Message not found in messages.yml: " + path);
            message = "&cMissing message: " + path;
        }
        return getPrefix() + ChatUtils.color(fill(message, replacements));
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
            plugin.getLogger().warning("Raw message/GUI item string not found: " + path);
            message = "&cMissing string: " + path;
        }
        return ChatUtils.color(fill(message, replacements));
    }

    public List<String> getFormattedLore(String path, String... replacements) {
        List<String> lore = config.getStringList(path);
        if (lore.isEmpty()) {
            plugin.getLogger().warning("Lore not found in config for path: " + path);
        }
        return lore.stream().map(line -> fill(ChatUtils.color(line), replacements)).collect(Collectors.toCollection(ArrayList::new));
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
        return config.getString("date_format", "dd/MM/yyyy 'à' HH:mm");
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
            Sound sound = NomsJeu.son(parts[0], null, null);
            if (sound == null) {
                throw new IllegalArgumentException("unknown sound " + parts[0]);
            }
            float volume = (parts.length > 1) ? Float.parseFloat(parts[1]) : 1.0f;
            float pitch = (parts.length > 2) ? Float.parseFloat(parts[2]) : 1.0f;
            player.playSound(player.getLocation(), sound, volume, pitch);
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Invalid sound configuration for key '" + soundKey + "': " + soundString + " - " + e.getMessage());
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
        String name = config.getString(path);
        Material material = name == null ? null : Material.matchMaterial(name);
        if (material == null) {
            plugin.getLogger().warning("Matière inconnue pour " + path + " : " + name + " (papier à la place)");
            return Material.PAPER;
        }
        return material;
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
                plugin.getLogger().warning("Invalid slot range in " + path + ": " + part);
            }
        }
        return slots;
    }

    public boolean isFillerEnabled() {
        return config.getBoolean("gui.filler_item.enabled", true);
    }
}
