package org.Cry_Legende.sHMails.model;

import java.util.function.Consumer;

/**
 * Ligne de chat attendue d'un joueur dont le client n'affiche pas les fenêtres : ce qu'on en fera, et jusqu'à quand. Passé ce
 * délai, sa ligne part dans le chat comme les autres : il a oublié le mail qu'il écrivait.
 */
public record ChatPrompt(Consumer<String> action, long expiresAt) {

    public boolean isExpired(long now) {
        return now > expiresAt;
    }
}
