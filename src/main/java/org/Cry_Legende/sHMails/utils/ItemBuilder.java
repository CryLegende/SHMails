package org.Cry_Legende.sHMails.utils;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;

/**
 * Items des menus. Les textes arrivent déjà colorés (ConfigManager) : ils ne sont pas recolorés ici, pour qu'un texte
 * de joueur inséré après les couleurs reste tel qu'il a été tapé.
 * <p>
 * Nom et description en texte à codes § : le serveur les convertit comme dans les versions précédentes (pas d'italique
 * après un code couleur), le rendu des menus ne change pas.
 */
@SuppressWarnings("deprecation")
public class ItemBuilder {
    private final ItemStack itemStack;
    private final ItemMeta itemMeta;

    public ItemBuilder(Material material) {
        this(new ItemStack(material));
    }

    public ItemBuilder(ItemStack item) {
        this.itemStack = item;
        this.itemMeta = itemStack.getItemMeta();
    }

    public ItemBuilder setName(String name) {
        itemMeta.setDisplayName(name);
        return this;
    }

    public ItemBuilder setLore(List<String> lore) {
        itemMeta.setLore(lore);
        return this;
    }

    public ItemStack build() {
        itemStack.setItemMeta(itemMeta);
        return itemStack;
    }
}
