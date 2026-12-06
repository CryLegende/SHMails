package org.Cry_Legende.sHMails.model;

import java.util.UUID;

/**
 * Réponse par le chat en attente : le mail auquel le joueur répond. Gardée d'un seul bloc et retirée d'un seul coup,
 * pour que le fil du chat ne lise jamais la moitié d'une réponse remplacée entre-temps.
 */
public record PendingChatReply(UUID mailId, UUID senderUuid, String senderName) {
}
