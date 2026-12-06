package org.Cry_Legende.sHMails.listeners;

import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.sHMails.manager.ConfigManager;
import org.Cry_Legende.sHMails.manager.MailManager;
import org.Cry_Legende.sHMails.model.PendingChatReply;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;

import java.util.UUID;

/**
 * Réponse à un mail tapée dans le chat (clients sans dialogue, ou dialogues coupés).
 * <p>
 * Écoute {@link AsyncPlayerChatEvent} : Paper le lance avant l'évènement de chat moderne, donc la réponse est prise
 * avant les mutes et les plugins de chat, et n'est jamais diffusée par eux.
 */
public class PlayerChatListener implements Listener {

    private final SHMails plugin;
    private final MailManager mailManager;
    private final ConfigManager configManager;

    public PlayerChatListener(SHMails plugin) {
        this.plugin = plugin;
        this.mailManager = plugin.getMailManager();
        this.configManager = plugin.getConfigManager();
    }

    @SuppressWarnings("deprecation") // voir la description de la classe
    @EventHandler(priority = EventPriority.LOW)
    public void onPlayerChat(AsyncPlayerChatEvent event) {
        if (plugin.chatReplies.isEmpty()) return;
        Player player = event.getPlayer();
        // Retirée d'un seul coup : la réponse est traitée une fois, avec les données d'un seul et même mail
        PendingChatReply pending = plugin.chatReplies.remove(player.getUniqueId());
        if (pending == null) return;

        event.setCancelled(true); // Empêche le message d'apparaître dans le chat public
        String messageContent = event.getMessage();
        // Fil du chat : la suite (mémoire des mails, sons) se fait sur le fil principal.
        plugin.getServer().getScheduler().runTask(plugin, () -> handleReply(player, messageContent, pending));
    }

    private void handleReply(Player player, String messageContent, PendingChatReply pending) {
        if (!player.isOnline()) return;
        UUID playerId = player.getUniqueId();

        if (configManager.isReplyCancelWord(messageContent)) {
            player.sendMessage(configManager.getMessage("reply_cancelled"));
            configManager.playSound(player, "reply_mode_cancel");
            return;
        }

        if (pending.senderUuid() == null || pending.senderName() == null) {
            player.sendMessage(configManager.getMessage("error_occurred")); // Erreur interne
            configManager.playSound(player, "action_error");
            return;
        }

        // Envoyer le nouveau mail (la réponse). Le mail d'origine n'est supprimé (de la boîte de celui qui répond)
        // qu'une fois la réponse remise : si la boîte du destinataire est pleine, il reste.
        mailManager.sendMail(playerId, player.getName(), pending.senderUuid(), pending.senderName(), messageContent, () -> {
            mailManager.deleteMail(playerId, pending.mailId());
            if (player.isOnline()) {
                player.sendMessage(configManager.getMessage("reply_message_sent", "%recipient%", pending.senderName()));
            }
        });
        // Le son "mail_sent" est déjà joué par mailManager.sendMail
    }
}
