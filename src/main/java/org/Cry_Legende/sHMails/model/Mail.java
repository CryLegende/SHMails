package org.Cry_Legende.sHMails.model;

import java.util.UUID;

/**
 * Mail dans la boîte d'un joueur : expéditeur, destinataire, objet, texte et date d'envoi, et ce qu'il est devenu
 * (répondu, archivé, signalé au staff ; 0 quand ce n'est pas le cas, sinon la date). Jamais modifié : un changement
 * d'état donne une copie. Identifié par son mailId.
 */
public final class Mail {

    /** Expéditeur d'un mail écrit par le serveur : aucun joueur n'a cet UUID. */
    public static final UUID SERVER = new UUID(0L, 0L);

    private final UUID mailId;
    private final UUID senderUUID;
    private final String senderName;
    private final UUID recipientUUID;
    private final String subject;
    private final String message;
    private final long timestamp;
    private final boolean island;
    private final long repliedAt;
    private final long archivedAt;
    private final long reportedAt;
    private final long reportClosedAt;

    /** Nouveau mail, daté de maintenant. */
    public Mail(UUID senderUUID, String senderName, UUID recipientUUID, String subject, String message, boolean island) {
        this(UUID.randomUUID(), senderUUID, senderName, recipientUUID, subject, message, System.currentTimeMillis(), island,
            0L, 0L, 0L, 0L);
    }

    /** Mail relu du stockage. */
    public Mail(UUID mailId, UUID senderUUID, String senderName, UUID recipientUUID, String subject, String message, long timestamp,
                boolean island, long repliedAt, long archivedAt, long reportedAt, long reportClosedAt) {
        this.mailId = mailId;
        this.senderUUID = senderUUID;
        this.senderName = senderName;
        this.recipientUUID = recipientUUID;
        this.subject = subject == null ? "" : subject;
        this.message = message;
        this.timestamp = timestamp;
        this.island = island;
        this.repliedAt = repliedAt;
        this.archivedAt = archivedAt;
        this.reportedAt = reportedAt;
        this.reportClosedAt = reportClosedAt;
    }

    private Mail state(long replied, long archived, long reported, long reportClosed) {
        return new Mail(mailId, senderUUID, senderName, recipientUUID, subject, message, timestamp, island,
            replied, archived, reported, reportClosed);
    }

    public Mail replied(long now) {
        return state(now, archivedAt, reportedAt, reportClosedAt);
    }

    public Mail archived(long now) {
        return state(repliedAt, now, reportedAt, reportClosedAt);
    }

    /** Sorti des archives, de nouveau dans la boîte. */
    public Mail restored() {
        return state(repliedAt, 0L, reportedAt, reportClosedAt);
    }

    public Mail reported(long now) {
        return state(repliedAt, archivedAt, now, 0L);
    }

    /** Signalement lu par le staff. */
    public Mail reportClosed(long now) {
        return state(repliedAt, archivedAt, reportedAt, now);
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

    /** Objet du mail, vide s'il n'en a pas. */
    public String getSubject() {
        return subject;
    }

    public String getMessage() {
        return message;
    }

    public long getTimestamp() {
        return timestamp;
    }

    /** Envoyé d'un coup à tous les membres d'une île. */
    public boolean isIsland() {
        return island;
    }

    public boolean isFromPlayer() {
        return !SERVER.equals(senderUUID);
    }

    public long getRepliedAt() {
        return repliedAt;
    }

    public long getArchivedAt() {
        return archivedAt;
    }

    public boolean isArchived() {
        return archivedAt > 0;
    }

    public long getReportedAt() {
        return reportedAt;
    }

    public long getReportClosedAt() {
        return reportClosedAt;
    }

    /** Signalé, et pas encore lu par le staff. */
    public boolean isReportOpen() {
        return reportedAt > 0 && reportClosedAt == 0;
    }

    /** Archivé avant cette date, et rien ne le retient : un mail signalé reste tant que le staff ne l'a pas lu. */
    public boolean isExpired(long archivedBefore) {
        return archivedAt > 0 && archivedAt <= archivedBefore && !isReportOpen();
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
