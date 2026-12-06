package org.Cry_Legende.sHMails.manager;

import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.sHMails.model.Mail;
import org.Cry_Legende.sHMails.utils.ChatUtils;
import org.Cry_Legende.sHMails.utils.ItemBuilder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class GUIManager {

    /** Boutons du menu, inscrits sur l'item : un clic se reconnaît sans relire la config ni comparer les noms. */
    public static final String BUTTON_PREVIOUS = "previous";
    public static final String BUTTON_NEXT = "next";
    public static final String BUTTON_CLOSE = "close";
    public static final String BUTTON_DELETE_ALL = "delete_all";
    public static final String BUTTON_INFO = "info";

    private final SHMails plugin;
    private final ConfigManager configManager;
    private final MailManager mailManager;
    private final NamespacedKey mailIdKey;
    private final NamespacedKey buttonKey;

    // Concurrentes : un départ de joueur (fil de monde possible) les vide pendant que le fil principal affiche un menu
    public final Map<UUID, Integer> currentPlayerPages = new ConcurrentHashMap<>();
    public final Map<UUID, UUID> viewingMailboxOwner = new ConcurrentHashMap<>();


    public GUIManager(SHMails plugin) {
        this.plugin = plugin;
        this.configManager = plugin.getConfigManager();
        this.mailManager = plugin.getMailManager();
        this.mailIdKey = new NamespacedKey(plugin, "mail_id");
        this.buttonKey = new NamespacedKey(plugin, "bouton");
    }

    /** Identifiant du mail porté par un item du menu. */
    public NamespacedKey getMailIdKey() {
        return mailIdKey;
    }

    /** Bouton porté par un item du menu (BUTTON_*). */
    public NamespacedKey getButtonKey() {
        return buttonKey;
    }

    public void openMailboxGUI(Player viewer, UUID mailOwnerUUID, int page) {
        openMailboxGUI(viewer, mailOwnerUUID, page, true);
    }

    /**
     * Menus de la boîte aux lettres : reconnus par leur porteur, sans comparer les titres à chaque clic du serveur.
     */
    public static final class MailboxHolder implements InventoryHolder {
        private Inventory inventory;

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    /**
     * @param reload true : charge les mails hors du thread principal s'ils ne sont pas encore en mémoire (ouverture,
     *               changement de page) ; false : affiche la mémoire telle quelle (juste après une suppression).
     *               La mémoire n'est jamais relue par-dessus : elle fait foi (voir MailManager#loadPlayerDataAsync).
     */
    public void openMailboxGUI(Player viewer, UUID mailOwnerUUID, int page, boolean reload) {
        OfflinePlayer mailOwner = Bukkit.getOfflinePlayer(mailOwnerUUID);
        // En réseau, le propriétaire peut n'être jamais venu sur ce serveur : la commande qui a choisi la boîte l'a déjà vérifié
        if (plugin.getNetwork() == null && !mailOwner.hasPlayedBefore() && !mailOwner.isOnline()) {
            viewer.sendMessage(configManager.getMessage("player_not_found", "%player%", mailOwnerUUID.toString()));
            configManager.playSound(viewer, "action_error");
            return;
        }

        Runnable render = () -> {
            // Parti pendant la lecture de la boîte : rien à afficher ni à retenir pour lui
            if (!viewer.isOnline()) {
                return;
            }
            List<Mail> mails = mailManager.getPlayerMails(mailOwnerUUID);

            if (mails.isEmpty() && viewer.getUniqueId().equals(mailOwnerUUID)) {
                viewer.sendMessage(configManager.getMessage("no_mails"));
            }

            UUID previousOwner = !viewer.getUniqueId().equals(mailOwnerUUID)
                ? viewingMailboxOwner.put(viewer.getUniqueId(), mailOwnerUUID)
                : viewingMailboxOwner.remove(viewer.getUniqueId());
            if (previousOwner != null && !previousOwner.equals(mailOwnerUUID)) {
                mailManager.releaseIfUnused(previousOwner);
            }

            List<Integer> mailSlots = configManager.getMailSlots();
            if (mailSlots.isEmpty()) {
                plugin.getLogger().severe("No mail slots defined in config.yml (gui.mail_slots)! GUI cannot be opened.");
                viewer.sendMessage(configManager.getMessage("error_occurred"));
                configManager.playSound(viewer, "action_error");
                return;
            }
            int itemsPerPage = mailSlots.size();
            int totalPages = Math.max(1, (int) Math.ceil((double) mails.size() / itemsPerPage));
            final int finalPage = Math.max(1, Math.min(page, totalPages));

            String title;
            if (!viewer.getUniqueId().equals(mailOwnerUUID)) {
                String ownerName = plugin.getNetwork() != null ? plugin.getNetwork().nameOf(mailOwnerUUID, null) : mailOwner.getName();
                title = configManager.getAdminGuiTitlePrefix()
                    + (ownerName != null ? ownerName : configManager.getRawMessage("messages.unknown_name"))
                    + configManager.getRawMessage("messages.admin_mails_view_title_pages",
                        "%page%", String.valueOf(finalPage), "%max_pages%", String.valueOf(totalPages));
            } else {
                title = configManager.getGuiTitle(finalPage, totalPages);
            }

            MailboxHolder holder = new MailboxHolder();
            Inventory gui = createInventory(holder, configManager.getGuiSize(), title);
            holder.inventory = gui;

            if (configManager.isFillerEnabled()) {
                Material fillerMat = configManager.getFillerMaterial();
                ItemStack filler = new ItemBuilder(fillerMat).setName(configManager.getFillerName()).build();
                Set<Integer> controlSlots = controlSlots(configManager);
                for (int i = 0; i < gui.getSize(); i++) {
                    if (!mailSlots.contains(i) && !controlSlots.contains(i)) {
                        gui.setItem(i, filler);
                    }
                }
            }

            int startIndex = (finalPage - 1) * itemsPerPage;
            Material mailMaterial = mailMaterial();
            for (int i = 0; i < itemsPerPage; i++) {
                int mailIndex = startIndex + i;
                if (mailIndex < mails.size()) {
                    Mail mail = mails.get(mailIndex);
                    int slotToPlace = mailSlots.get(i);
                    if (slotToPlace < gui.getSize()) {
                        gui.setItem(slotToPlace, createMailItem(mail, mailMaterial));
                    }
                }
            }

            addControlItems(gui, finalPage, totalPages, viewer.getUniqueId().equals(mailOwnerUUID));

            currentPlayerPages.put(viewer.getUniqueId(), finalPage);

            Bukkit.getScheduler().runTask(plugin, () -> {
                if (viewer.isOnline()) {
                    viewer.openInventory(gui);
                }
            });
        };
        if (reload) {
            mailManager.loadPlayerDataAsync(mailOwnerUUID, render, () -> {
                viewer.sendMessage(configManager.getMessage("error_occurred"));
                configManager.playSound(viewer, "action_error");
            });
        } else {
            render.run(); // thread principal (clic) : le menu est ouvert au tick suivant par le runTask ci-dessus
        }
    }

    @SuppressWarnings("deprecation") // titre en texte à codes § : rendu identique à celui des versions précédentes
    private static Inventory createInventory(InventoryHolder holder, int size, String title) {
        return Bukkit.createInventory(holder, size, title);
    }

    /** Cases des boutons (laissées sans vitre de remplissage), lues une fois par menu. */
    private static Set<Integer> controlSlots(ConfigManager cfgManager) {
        Set<Integer> slots = new HashSet<>();
        ConfigurationSection prevPageConfig = cfgManager.getGuiItemConfigSection("previous_page_item");
        ConfigurationSection nextPageConfig = cfgManager.getGuiItemConfigSection("next_page_item");
        ConfigurationSection closeConfig = cfgManager.getGuiItemConfigSection("close_item");
        ConfigurationSection deleteAllConfig = cfgManager.getGuiItemConfigSection("delete_all_mails_item");
        ConfigurationSection infoButtonConfig = cfgManager.getGuiItemConfigSection("info_button_item");

        if (prevPageConfig != null) slots.add(prevPageConfig.getInt("slot", -1));
        if (nextPageConfig != null) slots.add(nextPageConfig.getInt("slot", -1));
        if (closeConfig != null) slots.add(closeConfig.getInt("slot", -1));
        if (cfgManager.isDeleteAllMailsButtonEnabled() && deleteAllConfig != null) slots.add(deleteAllConfig.getInt("slot", -1));
        if (cfgManager.isInfoButtonEnabled() && infoButtonConfig != null) slots.add(infoButtonConfig.getInt("slot", -1));
        return slots;
    }


    /** Matière des mails (gui.mail_item.material), lue une fois par menu. */
    private Material mailMaterial() {
        Material material = Material.matchMaterial(configManager.getRawMessage("gui.mail_item.material", "PAPER").toUpperCase());
        if (material == null) {
            plugin.getLogger().warning("Invalid mail item material: " + configManager.getRawMessage("gui.mail_item.material") + ". Defaulting to PAPER.");
            material = Material.PAPER;
        }
        return material;
    }

    private ItemStack createMailItem(Mail mail, Material material) {
        String mailItemBaseKey = "gui.mail_item";

        String name = configManager.getRawMessage(mailItemBaseKey + ".name",
            "%sender%", mail.getSenderName() != null ? mail.getSenderName() : configManager.getRawMessage("messages.unknown_name")
        );

        List<String> baseLoreConfig = configManager.getFormattedLore(mailItemBaseKey + ".lore",
            "%date%", mailManager.formatDate(mail.getTimestamp())
        );

        // Ligne du texte du mail : retrait et couleur de gui.mail_item.message_line (%line% = la ligne). Le texte est
        // celui d'un joueur : inséré après les couleurs de la ligne, il s'affiche tel qu'il a été tapé.
        String messageLine = ChatUtils.color(configManager.getRawLine(mailItemBaseKey + ".message_line", "  &f%line%"));
        List<String> formattedMessageLines = new ArrayList<>();
        for (String line : mailManager.formatMessageForLore(mail.getMessage())) {
            formattedMessageLines.add(messageLine.replace("%line%", line));
        }

        List<String> finalLore = new ArrayList<>();
        for (String loreLineFromConfig : baseLoreConfig) {
            if (loreLineFromConfig.contains("%message%")) {
                // la ligne %message% est remplacée par toutes les lignes du texte
                finalLore.addAll(formattedMessageLines);
            } else {
                finalLore.add(loreLineFromConfig);
            }
        }

        ItemStack item = new ItemBuilder(material).setName(name).setLore(finalLore).build();
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(mailIdKey, PersistentDataType.STRING, mail.getMailId().toString());
            item.setItemMeta(meta);
        }
        return item;
    }

    /** Item de bouton : marqué avec son rôle pour être reconnu au clic. */
    private ItemStack button(ItemBuilder builder, String button) {
        ItemStack item = builder.build();
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(buttonKey, PersistentDataType.STRING, button);
            item.setItemMeta(meta);
        }
        return item;
    }

    private void addControlItems(Inventory gui, int currentPage, int totalPages, boolean isOwnerViewing) {
        ConfigurationSection prevPageConfig = configManager.getGuiItemConfigSection("previous_page_item");
        if (prevPageConfig != null && currentPage > 1) {
            Material mat = Material.matchMaterial(prevPageConfig.getString("material", "ARROW"));
            if (mat == null) mat = Material.ARROW;
            gui.setItem(prevPageConfig.getInt("slot"), button(new ItemBuilder(mat)
                .setName(configManager.getRawMessage("gui.previous_page_item.name"))
                .setLore(configManager.getFormattedLore("gui.previous_page_item.lore", "%previous_page%", String.valueOf(currentPage - 1))),
                BUTTON_PREVIOUS));
        }

        ConfigurationSection nextPageConfig = configManager.getGuiItemConfigSection("next_page_item");
        if (nextPageConfig != null && currentPage < totalPages) {
            Material mat = Material.matchMaterial(nextPageConfig.getString("material", "ARROW"));
            if (mat == null) mat = Material.ARROW;
            gui.setItem(nextPageConfig.getInt("slot"), button(new ItemBuilder(mat)
                .setName(configManager.getRawMessage("gui.next_page_item.name"))
                .setLore(configManager.getFormattedLore("gui.next_page_item.lore", "%next_page%", String.valueOf(currentPage + 1))),
                BUTTON_NEXT));
        }

        ConfigurationSection closeConfig = configManager.getGuiItemConfigSection("close_item");
        if (closeConfig != null) {
            Material closeMat = Material.matchMaterial(closeConfig.getString("material", "BARRIER"));
            if (closeMat == null) closeMat = Material.BARRIER;
            gui.setItem(closeConfig.getInt("slot"), button(new ItemBuilder(closeMat)
                .setName(configManager.getRawMessage("gui.close_item.name"))
                .setLore(configManager.getFormattedLore("gui.close_item.lore")),
                BUTTON_CLOSE));
        }

        if (isOwnerViewing && configManager.isDeleteAllMailsButtonEnabled()) {
            ConfigurationSection deleteAllConfig = configManager.getGuiItemConfigSection("delete_all_mails_item");
            if (deleteAllConfig != null) {
                Material mat = Material.matchMaterial(deleteAllConfig.getString("material", "LAVA_BUCKET"));
                if (mat != null) {
                    gui.setItem(deleteAllConfig.getInt("slot"), button(new ItemBuilder(mat)
                        .setName(configManager.getRawMessage("gui.delete_all_mails_item.name"))
                        .setLore(configManager.getFormattedLore("gui.delete_all_mails_item.lore")),
                        BUTTON_DELETE_ALL));
                } else {
                    plugin.getLogger().warning("Invalid material for delete_all_mails_item: " + deleteAllConfig.getString("material") + ". Item not added.");
                }
            }
        }

        if (configManager.isInfoButtonEnabled()) {
            ConfigurationSection infoConfig = configManager.getGuiItemConfigSection("info_button_item");
            if (infoConfig != null) {
                String materialName = infoConfig.getString("material", "BOOK").toUpperCase();
                Material mat = Material.matchMaterial(materialName);
                if (mat == null) {
                    plugin.getLogger().warning("Invalid material for info_button_item: " + materialName + ". Defaulting to BOOK.");
                    mat = Material.BOOK;
                }
                int slot = infoConfig.getInt("slot", 53); // Slot 53 = en bas à droite pour un GUI de 54 slots

                gui.setItem(slot, button(new ItemBuilder(mat)
                    .setName(configManager.getRawMessage("gui.info_button_item.name"))
                    .setLore(configManager.getFormattedLore("gui.info_button_item.lore")),
                    BUTTON_INFO));
            }
        }
    }

    public void clearViewerContext(UUID viewerId) {
        currentPlayerPages.remove(viewerId);
        UUID owner = viewingMailboxOwner.remove(viewerId);
        if (owner != null) {
            // Boîte d'un autre joueur consultée par un admin : libérée de la mémoire si plus personne ne s'en sert.
            mailManager.releaseIfUnused(owner);
        }
    }

    public boolean isViewedByAdmin(UUID mailOwnerUUID) {
        return viewingMailboxOwner.containsValue(mailOwnerUUID);
    }
}
