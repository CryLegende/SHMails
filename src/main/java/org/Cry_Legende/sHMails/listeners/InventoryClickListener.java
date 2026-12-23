package org.Cry_Legende.sHMails.listeners;

import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.sHMails.manager.MailMenu;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

/** Clics dans les menus du plugin : rien n'y entre ni n'en sort, et chaque case fait ce que le menu a prévu pour elle. */
public class InventoryClickListener implements Listener {

    private final SHMails plugin;

    public InventoryClickListener(SHMails plugin) {
        this.plugin = plugin;
    }

    // Un item glissé dans un menu disparaîtrait à sa fermeture
    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof MailMenu) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof MailMenu menu)) return;
        // Annulé avant tout le reste : un item posé dans le menu (clic ou touche numérique) disparaîtrait à sa fermeture
        event.setCancelled(true);
        // Les boutons ne sont que dans le menu : un item de l'inventaire du joueur ne déclenche rien
        if (!(event.getWhoClicked() instanceof Player player) || event.getClickedInventory() != menu.getInventory()) return;
        ClickType click = event.getClick();
        if (!click.isLeftClick() && !click.isRightClick() || click == ClickType.DOUBLE_CLICK) return;
        MailMenu.Action action = menu.action(event.getSlot());
        if (action != null) {
            plugin.onMain(() -> {
                if (player.isOnline()) action.run(player, click);
            });
        }
    }

    /** Menu fermé pour de bon (pas remplacé par un autre) : la boîte qu'un admin consultait n'a plus à rester en mémoire. */
    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getReason() != InventoryCloseEvent.Reason.OPEN_NEW
            && event.getInventory().getHolder(false) instanceof MailMenu) {
            plugin.getGuiManager().clearViewerContext(event.getPlayer().getUniqueId());
        }
    }
}
