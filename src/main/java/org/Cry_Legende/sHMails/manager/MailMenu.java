package org.Cry_Legende.sHMails.manager;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;

/**
 * Un menu du plugin, reconnu par son porteur sans comparer les titres. Il retient ce que fait chaque case : un clic agit
 * sur le mail ou le joueur affiché, même si la boîte a changé entre-temps.
 */
public final class MailMenu implements InventoryHolder {

    /** Ce que fait un clic sur une case. */
    public interface Action {
        void run(Player player, ClickType click);
    }

    private final Inventory inventory;
    private final Map<Integer, Action> actions = new HashMap<>();

    @SuppressWarnings("deprecation") // titre en texte à codes § : rendu identique à celui des versions précédentes
    MailMenu(int size, String title) {
        this.inventory = Bukkit.createInventory(this, size, title);
    }

    /** Pose un item ; {@code action} peut être null (simple information). */
    void set(int slot, ItemStack item, Action action) {
        inventory.setItem(slot, item);
        if (action != null) actions.put(slot, action);
    }

    /** Vide une case : son action ne se déclenche plus (deuxième clic avant que le menu soit reconstruit). */
    void clear(int slot) {
        inventory.setItem(slot, null);
        actions.remove(slot);
    }

    public Action action(int slot) {
        return actions.get(slot);
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }
}
