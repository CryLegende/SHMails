package org.Cry_Legende.sHMails.utils;

import org.Cry_Legende.sHSkins.api.SHSkinsAPI;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.UUID;

/**
 * Têtes de joueurs des menus. Le skin vient de SHSkins, qui garde en mémoire celui de chaque joueur du réseau : réponse
 * immédiate, sans requête. Un joueur dont il ne connaît pas le skin a une tête simple : lui donner un profil sans texture
 * ferait chercher son skin chez Mojang par le serveur, à chaque menu et pour rien sur un réseau hors ligne.
 */
public final class Heads {

    private Heads() {
    }

    public static ItemStack of(UUID uuid, String name) {
        try {
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            if (Bukkit.getPluginManager().isPluginEnabled("SHSkins")) {
                return Link.knows(uuid, name) ? Link.head(uuid, name) : head;
            }
            head.editMeta(SkullMeta.class, meta -> meta.setPlayerProfile(Bukkit.createProfile(uuid, name)));
            return head;
        } catch (LinkageError | RuntimeException e) {
            // SHSkins d'une autre version, ou pseudo que le jeu refuse : tête simple
            return new ItemStack(Material.PLAYER_HEAD);
        }
    }

    /** Seule classe qui touche à l'API de SHSkins : sans lui elle n'est jamais chargée. */
    private static final class Link {

        static boolean knows(UUID uuid, String name) {
            return SHSkinsAPI.getSkin(uuid).isPresent() || SHSkinsAPI.getSkin(name).isPresent();
        }

        static ItemStack head(UUID uuid, String name) {
            return SHSkinsAPI.createHead(uuid, name);
        }
    }
}
