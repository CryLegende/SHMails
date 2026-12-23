package org.Cry_Legende.sHMails.manager;

import org.Cry_Legende.sHMails.NomsJeu;
import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.sHMails.utils.ChatUtils;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

public class ConfigManager {

    public static final String MESSAGES_FILE = "messages.yml";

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

    /** Un chemin « gui.* » se lit dans config.yml, tout le reste dans messages.yml (avec ou sans « messages. »). */
    private String rawText(String path) {
        if (path.startsWith("gui.")) {
            return config.getString(path);
        }
        return messages.getString(path.startsWith("messages.") ? path.substring("messages.".length()) : path);
    }

    public String getPrefix() {
        return ChatUtils.color(config.getString("plugin_prefix", "&7[&bSHMails&7] "));
    }

    public String getMessage(String path, String... replacements) {
        String message = messages.getString(path);
        if (message == null) {
            plugin.getLogger().warning("Message not found in messages.yml: " + path);
            message = "&cMissing message: " + path;
        }
        for (int i = 0; i < replacements.length; i += 2) {
            if (i + 1 < replacements.length) {
                message = message.replace(replacements[i], replacements[i + 1]);
            }
        }
        return getPrefix() + ChatUtils.color(message);
    }

    public String getRawMessage(String path, String... replacements) {
        String message = rawText(path); // gui.* dans config.yml, le reste dans messages.yml
        if (message == null) {
            plugin.getLogger().warning("Raw message/GUI item string not found: " + path);
            message = "&cMissing string: " + path;
        }
        for (int i = 0; i < replacements.length; i += 2) {
            if (i + 1 < replacements.length) {
                message = message.replace(replacements[i], replacements[i + 1]);
            }
        }
        return ChatUtils.color(message);
    }

    /** Texte brut de config.yml (codes couleur non traduits), ou {@code def} s'il manque. */
    public String getRawLine(String path, String def) {
        String value = config.getString(path);
        return value == null ? def : value;
    }

    public List<String> getFormattedLore(String path, String... replacements) {
        List<String> lore = config.getStringList(path);
        if (lore.isEmpty()) {
            plugin.getLogger().warning("Lore not found in config for path: " + path);
        }

        List<String> coloredLore = lore.stream().map(ChatUtils::color).collect(Collectors.toList());
        for (int i = 0; i < replacements.length; i += 2) {
            if (i + 1 < replacements.length) {
                String placeholder = replacements[i];
                String value = replacements[i + 1];
                coloredLore.replaceAll(s -> s.replace(placeholder, value));
            }
        }
        return coloredLore;
    }


    /** Un joueur rendu muet par LiteBans ne peut envoyer aucun mail. */
    public boolean isMutedSendersBlocked() {
        return config.getBoolean("block_muted_senders", true);
    }

    public int getMaxMailsPerPlayer() {
        return config.getInt("max_mails_per_player", 30);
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

    public String getStorageType() {
        return config.getString("storage_type", "sqlite").toLowerCase();
    }

    public void playSound(Player player, String soundKey) {
        String soundString = config.getString("sounds." + soundKey, "");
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

    /** Mot tapé qui annule une réponse en cours (reply_cancel_words, majuscules ignorées). */
    public boolean isReplyCancelWord(String text) {
        for (String word : config.getStringList("reply_cancel_words")) {
            if (word.trim().equalsIgnoreCase(text)) {
                return true;
            }
        }
        return false;
    }

    public String getGuiTitle(int page, int maxPages) {
        return getRawMessage("gui.title",
            "%page%", String.valueOf(page),
            "%max_pages%", String.valueOf(maxPages));
    }

    public String getAdminGuiTitlePrefix() {
        return getRawMessage("messages.admin_mails_view_title_prefix");
    }

    public int getGuiSize() {
        return config.getInt("gui.size", 54);
    }

    public List<Integer> getMailSlots() {
        List<Integer> slots = new ArrayList<>();
        String slotsString = config.getString("gui.mail_slots", "11-15,20-24,29-33");
        if (slotsString == null || slotsString.isEmpty()) return slots;

        for (String part : slotsString.split(",")) {
            part = part.trim();
            if (part.contains("-")) {
                String[] range = part.split("-");
                try {
                    int start = Integer.parseInt(range[0].trim());
                    int end = Integer.parseInt(range[1].trim());
                    for (int i = start; i <= end; i++) {
                        slots.add(i);
                    }
                } catch (NumberFormatException e) {
                    plugin.getLogger().warning("Invalid slot range in gui.mail_slots: " + part);
                }
            } else {
                try {
                    slots.add(Integer.parseInt(part.trim()));
                } catch (NumberFormatException e) {
                    plugin.getLogger().warning("Invalid slot number in gui.mail_slots: " + part);
                }
            }
        }
        return slots;
    }

    public ConfigurationSection getGuiItemConfigSection(String itemKey) {
        return config.getConfigurationSection("gui." + itemKey);
    }

    public boolean isDeleteAllMailsButtonEnabled() {
        return config.getBoolean("gui.delete_all_mails_item.enabled", true);
    }

    public boolean isFillerEnabled() {
        return config.getBoolean("gui.filler_item.enabled", true);
    }

    public Material getFillerMaterial() {
        String matName = config.getString("gui.filler_item.material", "BLACK_STAINED_GLASS_PANE").toUpperCase();
        Material mat = Material.matchMaterial(matName);
        if (mat == null) {
            plugin.getLogger().warning("Invalid filler material: " + matName + ". Defaulting to BLACK_STAINED_GLASS_PANE.");
            return Material.BLACK_STAINED_GLASS_PANE;
        }
        return mat;
    }

    public String getFillerName() {
        return getRawMessage("gui.filler_item.name");
    }

    public boolean isInfoButtonEnabled() {
        return config.getBoolean("gui.info_button_item.enabled", true);
    }
}
