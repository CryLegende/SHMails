package org.Cry_Legende.sHMails.model;

import java.util.UUID;

/** Mail texte : expéditeur, destinataire, texte et date d'envoi. Identifié par son mailId. */
public final class Mail {
    private final UUID mailId;
    private final UUID senderUUID;
    private final String senderName;
    private final UUID recipientUUID;
    private final String message;
    private final long timestamp;

    /** Nouveau mail, daté de maintenant. */
    public Mail(UUID senderUUID, String senderName, UUID recipientUUID, String message) {
        this(UUID.randomUUID(), senderUUID, senderName, recipientUUID, message, System.currentTimeMillis());
    }

    /** Mail relu du stockage. */
    public Mail(UUID mailId, UUID senderUUID, String senderName, UUID recipientUUID, String message, long timestamp) {
        this.mailId = mailId;
        this.senderUUID = senderUUID;
        this.senderName = senderName;
        this.recipientUUID = recipientUUID;
        this.message = message;
        this.timestamp = timestamp;
    }

    public UUID getMailId() {
        return mailId;
    }

    public UUID getSenderUUID() {
        return senderUUID;
    }

    public String getSenderName() {
        return senderName;
    }

    public UUID getRecipientUUID() {
        return recipientUUID;
    }

    public String getMessage() {
        return message;
    }

    public long getTimestamp() {
        return timestamp;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Mail mail)) return false;
        return mailId.equals(mail.mailId);
    }

    @Override
    public int hashCode() {
        return mailId.hashCode();
    }
}
