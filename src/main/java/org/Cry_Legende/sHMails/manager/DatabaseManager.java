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
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Stockage SQLite des mails (shmails.db). */
public class DatabaseManager implements MailStore {

    private static final String TABLE_NAME = "player_mails_v2";
    /** Colonnes ajoutées à une base plus ancienne, avec la valeur que prennent les mails déjà enregistrés. */
    private static final Map<String, String> ADDED_COLUMNS = new LinkedHashMap<>();

    static {
        ADDED_COLUMNS.put("subject", "TEXT NOT NULL DEFAULT ''");
        ADDED_COLUMNS.put("island", "INTEGER NOT NULL DEFAULT 0");
        ADDED_COLUMNS.put("replied_at", "INTEGER NOT NULL DEFAULT 0");
        ADDED_COLUMNS.put("archived_at", "INTEGER NOT NULL DEFAULT 0");
        ADDED_COLUMNS.put("reported_at", "INTEGER NOT NULL DEFAULT 0");
        ADDED_COLUMNS.put("report_closed_at", "INTEGER NOT NULL DEFAULT 0");
    }

    private static final String COLUMNS = "mail_id, recipient_uuid, sender_uuid, sender_name, message, timestamp, "
        + String.join(", ", ADDED_COLUMNS.keySet());

    /** Ce que l'ouverture de la base a fait : mails présents et colonnes ajoutées (aucune quand elle est à jour). */
    public record Opened(int mails, List<String> addedColumns) {
    }

    private final File file;
    private final String url;
    /** Table prête. Faux tant que la base n'a pas pu s'ouvrir : chaque demande réessaie, elle échoue sans rien perdre d'ici là. */
    private volatile boolean ready;

    public DatabaseManager(File dataFolder) {
        this.file = new File(dataFolder, "shmails.db");
        this.url = "jdbc:sqlite:" + file.getAbsolutePath();
    }

    private Connection connect() throws SQLException {
        if (!ready) initializeDatabase();
        return DriverManager.getConnection(url);
    }

    /**
     * Crée la table et l'index des boîtes s'ils manquent, et ajoute à une base plus ancienne les colonnes qui lui manquent.
     * Tout ou rien : une erreur laisse la base telle qu'elle était. Les mails déjà enregistrés ne sont pas touchés.
     */
    public Opened initializeDatabase() throws SQLException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try (Connection conn = DriverManager.getConnection(url); Statement stmt = conn.createStatement()) {
            conn.setAutoCommit(false);
            stmt.execute("CREATE TABLE IF NOT EXISTS " + TABLE_NAME + " ("
                + "mail_id TEXT PRIMARY KEY NOT NULL, "
                + "recipient_uuid TEXT NOT NULL, "
                + "sender_uuid TEXT NOT NULL, "
                + "sender_name TEXT NOT NULL, "
                + "message TEXT NOT NULL, "
                + "timestamp INTEGER NOT NULL "
                + ");");
            Set<String> present = new HashSet<>();
            try (ResultSet rs = stmt.executeQuery("PRAGMA table_info(" + TABLE_NAME + ")")) {
                while (rs.next()) {
                    present.add(rs.getString("name"));
                }
            }
            List<String> added = new ArrayList<>();
            for (Map.Entry<String, String> column : ADDED_COLUMNS.entrySet()) {
                if (!present.contains(column.getKey())) {
                    stmt.execute("ALTER TABLE " + TABLE_NAME + " ADD COLUMN " + column.getKey() + " " + column.getValue());
                    added.add(column.getKey());
                }
            }
            // Une boîte se lit par destinataire : sans index, chaque ouverture parcourt toute la table
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_" + TABLE_NAME + "_recipient ON " + TABLE_NAME
                + " (recipient_uuid, timestamp)");
            int mails;
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM " + TABLE_NAME)) {
                mails = rs.next() ? rs.getInt(1) : 0;
            }
            conn.commit();
            ready = true;
            return new Opened(mails, added);
        }
    }

    @Override
    public void insert(Mail mail) throws SQLException {
        String sql = "INSERT INTO " + TABLE_NAME + "(" + COLUMNS + ") VALUES(?,?,?,?,?,?,?,?,?,?,?,?)";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, mail.getMailId().toString());
            pstmt.setString(2, mail.getRecipientUUID().toString());
            pstmt.setString(3, mail.getSenderUUID().toString());
            pstmt.setString(4, mail.getSenderName());
            pstmt.setString(5, mail.getMessage());
            pstmt.setLong(6, mail.getTimestamp());
            pstmt.setString(7, mail.getSubject());
            pstmt.setInt(8, mail.isIsland() ? 1 : 0);
            pstmt.setLong(9, mail.getRepliedAt());
            pstmt.setLong(10, mail.getArchivedAt());
            pstmt.setLong(11, mail.getReportedAt());
            pstmt.setLong(12, mail.getReportClosedAt());
            pstmt.executeUpdate();
        }
    }

    @Override
    public List<Mail> load(UUID owner) throws SQLException {
        return select(" WHERE recipient_uuid = ? ORDER BY timestamp DESC", owner.toString());
    }

    @Override
    public List<Mail> openReports() throws SQLException {
        return select(" WHERE reported_at > 0 AND report_closed_at = 0 ORDER BY reported_at", null);
    }

    private List<Mail> select(String where, String parameter) throws SQLException {
        List<Mail> mails = new ArrayList<>();
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement("SELECT " + COLUMNS + " FROM " + TABLE_NAME + where)) {
            if (parameter != null) {
                pstmt.setString(1, parameter);
            }
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    mails.add(new Mail(
                        UUID.fromString(rs.getString("mail_id")),
                        UUID.fromString(rs.getString("sender_uuid")),
                        rs.getString("sender_name"),
                        UUID.fromString(rs.getString("recipient_uuid")),
                        rs.getString("subject"),
                        rs.getString("message"),
                        rs.getLong("timestamp"),
                        rs.getInt("island") != 0,
                        rs.getLong("replied_at"),
                        rs.getLong("archived_at"),
                        rs.getLong("reported_at"),
                        rs.getLong("report_closed_at")));
                }
            }
        }
        return mails;
    }

    @Override
    public void update(Collection<Mail> mails) throws SQLException {
        String sql = "UPDATE " + TABLE_NAME + " SET replied_at = ?, archived_at = ?, reported_at = ?, report_closed_at = ? "
            + "WHERE mail_id = ? AND recipient_uuid = ?";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            conn.setAutoCommit(false);
            for (Mail mail : mails) {
                pstmt.setLong(1, mail.getRepliedAt());
                pstmt.setLong(2, mail.getArchivedAt());
                pstmt.setLong(3, mail.getReportedAt());
                pstmt.setLong(4, mail.getReportClosedAt());
                pstmt.setString(5, mail.getMailId().toString());
                pstmt.setString(6, mail.getRecipientUUID().toString());
                pstmt.addBatch();
            }
            pstmt.executeBatch();
            conn.commit();
        }
    }

    @Override
    public int purge(long archivedBefore) throws SQLException {
        String sql = "DELETE FROM " + TABLE_NAME + " WHERE archived_at > 0 AND archived_at <= ? "
            + "AND NOT (reported_at > 0 AND report_closed_at = 0)";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setLong(1, archivedBefore);
            return pstmt.executeUpdate();
        }
    }
}
