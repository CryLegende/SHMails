package org.Cry_Legende.sHMails.model;

import java.util.UUID;

/** Joueur à qui on écrit, connecté ou non. */
public record Recipient(UUID uuid, String name) {
}
