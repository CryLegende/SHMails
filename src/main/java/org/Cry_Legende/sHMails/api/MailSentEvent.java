package org.Cry_Legende.sHMails.api;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;
import org.jetbrains.annotations.NotNull;

/**
 * Un mail vient d'être remis dans la boîte d'un joueur, quel que soit le moyen : commande, dialogue de réponse ou
 * réponse par le chat. Lancé sur le fil principal, pour les plugins qui lisent ce que les joueurs s'écrivent.
 */
public final class MailSentEvent extends PlayerEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final String recipientName;
    private final String message;

    public MailSentEvent(@NotNull Player sender, @NotNull String recipientName, @NotNull String message) {
        super(sender);
        this.recipientName = recipientName;
        this.message = message;
    }

    /** Pseudo de celui qui reçoit le mail, connecté ou non. */
    public @NotNull String getRecipientName() {
        return recipientName;
    }

    /** Texte du mail, tel qu'il a été tapé. */
    public @NotNull String getMessage() {
        return message;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLERS;
    }

    public static @NotNull HandlerList getHandlerList() {
        return HANDLERS;
    }
}
