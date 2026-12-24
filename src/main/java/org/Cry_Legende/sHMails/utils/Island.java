package org.Cry_Legende.sHMails.utils;

import com.bgsoftware.superiorskyblock.api.SuperiorSkyblockAPI;
import com.bgsoftware.superiorskyblock.api.wrappers.SuperiorPlayer;
import org.Cry_Legende.sHMails.model.Recipient;
import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Membres de l'île d'un joueur, lus dans SuperiorSkyblock2. Sans lui, personne n'a d'île ici. */
public final class Island {

    private Island() {
    }

    /** Les autres membres de l'île du joueur, chef compris, connectés ou non ; vide s'il est seul ou sans île. */
    public static List<Recipient> otherMembers(UUID player, Logger logger) {
        if (!Bukkit.getPluginManager().isPluginEnabled("SuperiorSkyblock2")) {
            return List.of();
        }
        try {
            return Link.otherMembers(player);
        } catch (LinkageError | RuntimeException e) {
            logger.log(Level.WARNING, "Membres de l'île illisibles dans SuperiorSkyblock2", e);
            return List.of();
        }
    }

    /** Seule classe qui touche à SuperiorSkyblock2 : sans lui elle n'est jamais chargée. */
    private static final class Link {

        static List<Recipient> otherMembers(UUID player) {
            // Cette recherche ne crée jamais de joueur dans SuperiorSkyblock2
            SuperiorPlayer self = SuperiorSkyblockAPI.getPlayers().getPlayersContainer().getSuperiorPlayer(player);
            if (self == null || self.getIsland() == null) {
                return List.of();
            }
            List<Recipient> members = new ArrayList<>();
            for (SuperiorPlayer member : self.getIsland().getIslandMembers(true)) {
                if (!member.getUniqueId().equals(player)) {
                    members.add(new Recipient(member.getUniqueId(), member.getName()));
                }
            }
            return members;
        }
    }
}
