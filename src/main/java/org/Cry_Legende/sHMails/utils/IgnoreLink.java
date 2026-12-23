package org.Cry_Legende.sHMails.utils;

import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Joueurs ignorés avec /ignore, lus par l'API de SHIgnore (réponse immédiate, depuis la mémoire). SHIgnore filtre déjà la
 * commande /mail ; ce lien donne la même réponse aux mails écrits dans une fenêtre. Sans SHIgnore, personne n'est ignoré.
 */
public final class IgnoreLink {

    /** Droit de SHIgnore : ses mails passent toujours. */
    private static final String BYPASS = "shignore.bypass";

    /** Ce qui empêche un joueur d'écrire à un autre. */
    public enum Block {
        NONE,
        /** Le destinataire ignore l'auteur. */
        BY_RECIPIENT,
        /** L'auteur ignore le destinataire, qui ne pourrait pas lui répondre. */
        BY_AUTHOR
    }

    private final Logger logger;
    private final Method ignores;

    public IgnoreLink(Logger logger, boolean ignoreEnabled) {
        this.logger = logger;
        Method method = null;
        if (ignoreEnabled) {
            try {
                method = Class.forName("org.Cry_Legende.sHIgnore.SHIgnoreAPI").getMethod("ignore", UUID.class, UUID.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                logger.log(Level.WARNING, "API de SHIgnore introuvable : /ignore ne bloque que la commande /mail", e);
            }
        }
        this.ignores = method;
    }

    public Block check(Player author, UUID recipient) {
        if (ignores == null || author.hasPermission(BYPASS)) return Block.NONE;
        UUID id = author.getUniqueId();
        if (ignores(recipient, id)) return Block.BY_RECIPIENT;
        return ignores(id, recipient) ? Block.BY_AUTHOR : Block.NONE;
    }

    private boolean ignores(UUID player, UUID target) {
        try {
            return (boolean) ignores.invoke(null, player, target);
        } catch (ReflectiveOperationException | RuntimeException e) {
            logger.log(Level.WARNING, "Lecture de /ignore impossible dans SHIgnore", e);
            return false;
        }
    }
}
