package org.Cry_Legende.sHMails.listeners;

import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.sHMails.manager.ConfigManager;
import org.Cry_Legende.sHMails.manager.GUIManager;
import org.Cry_Legende.sHMails.manager.MailManager;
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

    /** Arrivée : la boîte est lue par le fil de stockage, puis le rappel de connexion est envoyé après son délai. */
    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        mailManager.load(player.getUniqueId(), () -> {
            long delay = configManager.getLoginNotificationDelayTicks();
            if (delay >= 0 && SHMails.isHere(player)) {
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> remind(player), delay);
            }
        }, null);
    }

    /** Mails auxquels le joueur n'a pas répondu (les archives ne comptent pas) et, pour le staff, mails signalés à lire. */
    private void remind(Player player) {
        if (!SHMails.isHere(player)) return;
        int unanswered = mailManager.countUnanswered(player.getUniqueId());
        int reports = player.hasPermission(GUIManager.REPORTS_PERMISSION) ? mailManager.getOpenReports() : 0;
        if (unanswered > 0) {
            configManager.send(player, "mail_received_while_offline", "%mails%", configManager.count("mail", unanswered));
        }
        if (reports > 0) {
            configManager.send(player, "reports_reminder", "%reports%", configManager.count("report", reports));
        }
        if (unanswered > 0 || reports > 0) {
            configManager.playSound(player, "mail_received");
        }
    }

    /** Départ (peut arriver sur un fil de monde) : seules des tables concurrentes sont touchées ici. */
    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        mailManager.unload(uuid);
        guiManager.clearViewerContext(uuid);
        plugin.chatPrompts.remove(uuid);
    }
}
