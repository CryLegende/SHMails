package org.Cry_Legende.sHMails.listeners;

import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.sHMails.manager.ConfigManager;
import org.Cry_Legende.sHMails.manager.GUIManager;
import org.Cry_Legende.sHMails.manager.MailManager;
import org.Cry_Legende.sHMails.network.NetworkMails;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.UUID;

public class PlayerJoinListener implements Listener {

    private final SHMails plugin;
    private final MailManager mailManager;
    private final ConfigManager configManager;
    private final GUIManager guiManager;


    public PlayerJoinListener(SHMails plugin) {
        this.plugin = plugin;
        this.mailManager = plugin.getMailManager();
        this.configManager = plugin.getConfigManager();
        this.guiManager = plugin.getGuiManager();
    }

    /** Arrivée : la boîte est lue par le fil de stockage, puis la notification de connexion est envoyée. */
    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        NetworkMails network = plugin.getNetwork();
        if (network != null) {
            network.joined(player, count -> notifyMails(player, count));
            return;
        }
        UUID uuid = player.getUniqueId();
        mailManager.loadPlayerDataAsync(uuid, () -> {
            if (player.isOnline()) {
                notifyMails(player, mailManager.getMailCount(uuid));
            }
        });
    }

    /** Notification de connexion : nombre de mails dans la boîte, après le délai de la configuration. */
    private void notifyMails(Player player, int mailCount) {
        long delay = configManager.getLoginNotificationDelayTicks();
        if (delay < 0 || mailCount <= 0) {
            return;
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                player.sendMessage(configManager.getMessage("mail_received_while_offline", "%count%", String.valueOf(mailCount)));
                configManager.playSound(player, "mail_received");
            }
        }, delay);
    }

    /** Départ (peut arriver sur un fil de monde) : seules des tables concurrentes sont touchées ici. */
    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        mailManager.unloadPlayerData(uuid);
        guiManager.clearViewerContext(uuid);
        // Sans réseau, l'espionnage reste allumé jusqu'à ce que l'admin le coupe (spies.yml) ; en réseau il est relu
        // en base à chaque arrivée.
        if (plugin.getNetwork() != null) {
            plugin.getMailSpies().remove(uuid);
        }
        plugin.chatReplies.remove(uuid);
    }
}
