package org.Cry_Legende.sHMails.listeners;

import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.sHMails.manager.ConfigManager;
import org.Cry_Legende.sHMails.model.ChatPrompt;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;

/**
 * Texte attendu dans le chat par un joueur dont le client n'affiche pas les fenêtres (ou quand elles sont coupées).
 * <p>
 * Écoute {@link AsyncPlayerChatEvent} : Paper le lance avant l'évènement de chat moderne, donc la ligne est prise avant les
 * mutes et les plugins de chat, et n'est jamais diffusée par eux. Le mute est vérifié à l'envoi du mail.
 */
public class PlayerChatListener implements Listener {

    private final SHMails plugin;

    public PlayerChatListener(SHMails plugin) {
        this.plugin = plugin;
    }

    @SuppressWarnings("deprecation") // voir la description de la classe
    @EventHandler(priority = EventPriority.LOW)
    public void onPlayerChat(AsyncPlayerChatEvent event) {
        if (plugin.chatPrompts.isEmpty()) return;
        Player player = event.getPlayer();
        // Retirée d'un seul coup : la ligne est traitée une fois
        ChatPrompt prompt = plugin.chatPrompts.remove(player.getUniqueId());
        if (prompt == null) return;

        event.setCancelled(true); // Empêche le message d'apparaître dans le chat public
        String text = event.getMessage();
        // Le joueur n'a pas encore lu que le délai est passé (serveur en retard) : sa ligne ne se publie pas
        boolean expired = prompt.isExpired(System.currentTimeMillis());
        // Fil du chat : la suite (mémoire des mails, sons) se fait sur le fil principal
        plugin.onMain(() -> {
            if (!SHMails.isHere(player)) return;
            ConfigManager config = plugin.getConfigManager();
            if (expired) {
                config.send(player, "chat_expired");
            } else if (config.isReplyCancelWord(text.strip())) {
                config.send(player, "reply_cancelled");
                config.playSound(player, "reply_mode_cancel");
            } else {
                prompt.action().accept(text);
            }
        });
    }
}
