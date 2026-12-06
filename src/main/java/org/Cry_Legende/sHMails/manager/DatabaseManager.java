package org.Cry_Legende.sHMails.manager;

import org.Cry_Legende.sHMails.model.Mail;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Stockage SQLite des mails (shmails.db). Toutes les méthodes sont synchrones : elles ne sont appelées que depuis le
 * fil de stockage du plugin ({@link StorageThread}), qui les passe une par une dans l'ordre des demandes.
 */
public class DatabaseManager {

    private static final String TABLE_NAME = "player_mails_v2";

    private final File file;
    private final String url;

    public DatabaseManager(File dataFolder) {
        this.file = new File(dataFolder, "shmails.db");
        this.url = "jdbc:sqlite:" + file.getAbsolutePath();
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(url);
    }

    /** Crée la table et l'index des boîtes s'ils manquent ; les mails déjà enregistrés ne sont pas touchés. */
    public void initializeDatabase() throws SQLException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try (Connection conn = connect(); Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE IF NOT EXISTS " + TABLE_NAME + " ("
                + "mail_id TEXT PRIMARY KEY NOT NULL, "
                + "recipient_uuid TEXT NOT NULL, "
                + "sender_uuid TEXT NOT NULL, "
                + "sender_name TEXT NOT NULL, "
                + "message TEXT NOT NULL, "
                + "timestamp INTEGER NOT NULL "
                + ");");
            // Une boîte se lit par destinataire : sans index, chaque ouverture parcourt toute la table
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_" + TABLE_NAME + "_recipient ON " + TABLE_NAME
                + " (recipient_uuid, timestamp)");
        }
    }

    public void insertMail(Mail mail) throws SQLException {
        String sql = "INSERT INTO " + TABLE_NAME + "(mail_id, recipient_uuid, sender_uuid, sender_name, message, timestamp) "
            + "VALUES(?,?,?,?,?,?)";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, mail.getMailId().toString());
            pstmt.setString(2, mail.getRecipientUUID().toString());
            pstmt.setString(3, mail.getSenderUUID().toString());
            pstmt.setString(4, mail.getSenderName());
            pstmt.setString(5, mail.getMessage());
            pstmt.setLong(6, mail.getTimestamp());
            pstmt.executeUpdate();
        }
    }

    /** Boîte d'un joueur, du plus récent au plus ancien. Une erreur remonte : une boîte illisible n'est jamais vide. */
    public List<Mail> loadMailsForPlayer(UUID recipientUUID) throws SQLException {
        List<Mail> mails = new ArrayList<>();
        String sql = "SELECT mail_id, sender_uuid, sender_name, message, timestamp FROM " + TABLE_NAME
            + " WHERE recipient_uuid = ? ORDER BY timestamp DESC";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, recipientUUID.toString());
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    mails.add(new Mail(
                        UUID.fromString(rs.getString("mail_id")),
                        UUID.fromString(rs.getString("sender_uuid")),
                        rs.getString("sender_name"),
                        recipientUUID,
                        rs.getString("message"),
                        rs.getLong("timestamp")));
                }
            }
        }
        return mails;
    }

    /** Tous les mails de la table, pour la reprise en base partagée (mode réseau). */
    public List<Mail> loadAllMails() throws SQLException {
        List<Mail> mails = new ArrayList<>();
        String sql = "SELECT mail_id, recipient_uuid, sender_uuid, sender_name, message, timestamp FROM " + TABLE_NAME;
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql);
             ResultSet rs = pstmt.executeQuery()) {
            while (rs.next()) {
                mails.add(new Mail(
                    UUID.fromString(rs.getString("mail_id")),
                    UUID.fromString(rs.getString("sender_uuid")),
                    rs.getString("sender_name"),
                    UUID.fromString(rs.getString("recipient_uuid")),
                    rs.getString("message"),
                    rs.getLong("timestamp")));
            }
        }
        return mails;
    }

    /** Retire le mail de la boîte de ce joueur seulement (un admin qui répond depuis la boîte d'un autre n'y touche pas). */
    public void deleteMail(UUID recipientUUID, UUID mailId) throws SQLException {
        try (Connection conn = connect();
             PreparedStatement pstmt = conn.prepareStatement("DELETE FROM " + TABLE_NAME + " WHERE mail_id = ? AND recipient_uuid = ?")) {
            pstmt.setString(1, mailId.toString());
            pstmt.setString(2, recipientUUID.toString());
            pstmt.executeUpdate();
        }
    }

    public void deleteAllMailsForPlayer(UUID recipientUUID) throws SQLException {
        try (Connection conn = connect();
             PreparedStatement pstmt = conn.prepareStatement("DELETE FROM " + TABLE_NAME + " WHERE recipient_uuid = ?")) {
            pstmt.setString(1, recipientUUID.toString());
            pstmt.executeUpdate();
        }
    }
}
