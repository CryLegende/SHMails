package org.Cry_Legende.sHMails.listeners;

import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.sHMails.dialog.ReplyDialogs;
import org.Cry_Legende.sHMails.manager.ConfigManager;
import org.Cry_Legende.sHMails.manager.GUIManager;
import org.Cry_Legende.sHMails.manager.MailManager;
import org.Cry_Legende.sHMails.model.Mail;
import org.Cry_Legende.sHMails.model.PendingChatReply;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.UUID;

public class InventoryClickListener implements Listener {

    private final SHMails plugin;
    private final ConfigManager configManager;
    private final MailManager mailManager;
    private final GUIManager guiManager;

    public InventoryClickListener(SHMails plugin) {
        this.plugin = plugin;
        this.configManager = plugin.getConfigManager();
        this.mailManager = plugin.getMailManager();
        this.guiManager = plugin.getGuiManager();
    }

    // Le son de fermeture est joué au clic sur le bouton fermer ; le contexte est vidé à ce clic ou à la déconnexion.

    // Un item glissé dans la boîte aux lettres disparaîtrait à la fermeture du menu.
    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (isMailGui(event.getView())) {
            event.setCancelled(true);
        }
    }

    // Reconnu par le porteur du menu : la comparaison de titres recolorait la config à chaque clic du serveur
    // et plantait (indexOf("(") = -1) si gui.title n'avait pas de parenthèse.
    private static boolean isMailGui(InventoryView view) {
        return view.getTopInventory().getHolder(false) instanceof GUIManager.MailboxHolder;
    }


    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!isMailGui(event.getView())) return;
        // Annulé avant le test de case vide : un item posé dans le menu (clic ou touche numérique)
        // disparaîtrait à sa fermeture.
        event.setCancelled(true);
        Inventory clickedInventory = event.getClickedInventory();
        // Les boutons ne sont que dans le menu : un item de l'inventaire du joueur ne déclenche rien.
        if (clickedInventory == null || clickedInventory != event.getView().getTopInventory()) return;
        ItemStack clickedItem = event.getCurrentItem();
        if (clickedItem == null || clickedItem.getType() == Material.AIR) return;
        ItemMeta clickedMeta = clickedItem.getItemMeta();
        if (clickedMeta == null) return;

        UUID mailOwnerUUID = guiManager.viewingMailboxOwner.getOrDefault(player.getUniqueId(), player.getUniqueId());
        int currentPage = guiManager.currentPlayerPages.getOrDefault(player.getUniqueId(), 1);

        // Boutons et mails sont reconnus à la marque posée sur l'item par le menu
        PersistentDataContainer container = clickedMeta.getPersistentDataContainer();
        String button = container.get(guiManager.getButtonKey(), PersistentDataType.STRING);
        if (button != null) {
            switch (button) {
                case GUIManager.BUTTON_PREVIOUS -> {
                    if (currentPage > 1) {
                        guiManager.openMailboxGUI(player, mailOwnerUUID, currentPage - 1);
                        configManager.playSound(player, "gui_page");
                    }
                }
                case GUIManager.BUTTON_NEXT -> {
                    int itemsPerPage = Math.max(1, configManager.getMailSlots().size());
                    int totalPages = Math.max(1, (int) Math.ceil((double) mailManager.getMailCount(mailOwnerUUID) / itemsPerPage));
                    if (currentPage < totalPages) {
                        guiManager.openMailboxGUI(player, mailOwnerUUID, currentPage + 1);
                        configManager.playSound(player, "gui_page");
                    }
                }
                case GUIManager.BUTTON_CLOSE -> {
                    player.closeInventory();
                    guiManager.clearViewerContext(player.getUniqueId());
                    configManager.playSound(player, "gui_close");
                }
                case GUIManager.BUTTON_DELETE_ALL -> {
                    if (configManager.isDeleteAllMailsButtonEnabled() && player.getUniqueId().equals(mailOwnerUUID)) {
                        mailManager.deleteAllMailsForPlayer(player.getUniqueId());
                        player.sendMessage(configManager.getMessage("mail_deleted"));
                        // Mémoire déjà vidée : on l'affiche telle quelle (une relecture pourrait devancer la suppression).
                        guiManager.openMailboxGUI(player, player.getUniqueId(), 1, false);
                        configManager.playSound(player, "mail_deleted");
                    }
                }
                default -> {
                    // bouton d'information : rien à faire
                }
            }
            return;
        }

        String mailIdText = container.get(guiManager.getMailIdKey(), PersistentDataType.STRING);
        if (mailIdText == null) return;
        UUID mailId = UUID.fromString(mailIdText);
        Mail mail = mailManager.getMailById(mailOwnerUUID, mailId);

        if (mail == null) {
            player.sendMessage(configManager.getMessage("error_mail_not_found"));
            configManager.playSound(player, "action_error");
            guiManager.openMailboxGUI(player, mailOwnerUUID, currentPage);
            return;
        }

        boolean isAdminViewing = !player.getUniqueId().equals(mailOwnerUUID);
        if (isAdminViewing && !player.hasPermission("shmails.admin.view.interact")) {
            player.sendMessage(configManager.getMessage("error_cannot_interact_adminview"));
            configManager.playSound(player, "action_error");
            return;
        }
        if (event.getClick() == ClickType.LEFT) { // Répondre
            if (mail.getSenderUUID().equals(player.getUniqueId())) {
                player.sendMessage(configManager.getMessage("reply_cannot_self"));
                configManager.playSound(player, "action_error");
                return;
            }

            // Clients 1.21.6+ : la réponse se saisit dans un dialogue (mêmes envoi et limites qu'au chat).
            ReplyDialogs dialogs = plugin.getReplyDialogs();
            if (dialogs != null && dialogs.open(player, mail)) {
                guiManager.clearViewerContext(player.getUniqueId());
                configManager.playSound(player, "reply_mode_enter");
                return;
            }

            plugin.chatReplies.put(player.getUniqueId(),
                new PendingChatReply(mail.getMailId(), mail.getSenderUUID(), mail.getSenderName()));

            player.closeInventory();
            guiManager.clearViewerContext(player.getUniqueId());
            player.sendMessage(configManager.getMessage("reply_enter_mode", "%sender%", mail.getSenderName()));
            configManager.playSound(player, "reply_mode_enter");

        } else if (event.getClick() == ClickType.RIGHT) { // Supprimer
            mailManager.deleteMail(mailOwnerUUID, mailId);
            player.sendMessage(configManager.getMessage("mail_deleted"));
            configManager.playSound(player, "mail_deleted");
            // Le mail disparaît tout de suite du menu encore ouvert, puis le menu est reconstruit depuis la mémoire
            // (déjà à jour) : relire le stockage ici pouvait devancer la suppression et réafficher le mail.
            clickedInventory.setItem(event.getSlot(), null);
            guiManager.openMailboxGUI(player, mailOwnerUUID, currentPage, false);
        }
    }
}
