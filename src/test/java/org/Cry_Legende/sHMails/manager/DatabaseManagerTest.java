package org.Cry_Legende.sHMails.manager;

import org.Cry_Legende.sHMails.model.Mail;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseManagerTest {

    @TempDir
    Path dir;

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    /** Table et insertion de la 1.7.0. */
    private static final String OLD_TABLE = "CREATE TABLE player_mails_v2 (mail_id TEXT PRIMARY KEY NOT NULL, recipient_uuid TEXT NOT NULL, "
        + "sender_uuid TEXT NOT NULL, sender_name TEXT NOT NULL, message TEXT NOT NULL, timestamp INTEGER NOT NULL )";
    private static final String OLD_INSERT = "INSERT INTO player_mails_v2(mail_id, recipient_uuid, sender_uuid, sender_name, message, timestamp) "
        + "VALUES(?,?,?,?,?,?)";

    private Connection open() throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + new File(dir.toFile(), "shmails.db").getAbsolutePath());
    }

    private static Mail mail(UUID sender, String name, UUID recipient, String text, long date) {
        return new Mail(UUID.randomUUID(), sender, name, recipient, "", text, date, false, 0, 0, 0, 0);
    }

    private static void insertOld(Connection c, Mail mail) throws SQLException {
        try (PreparedStatement st = c.prepareStatement(OLD_INSERT)) {
            st.setString(1, mail.getMailId().toString());
            st.setString(2, mail.getRecipientUUID().toString());
            st.setString(3, mail.getSenderUUID().toString());
            st.setString(4, mail.getSenderName());
            st.setString(5, mail.getMessage());
            st.setLong(6, mail.getTimestamp());
            st.executeUpdate();
        }
    }

    /** La base ne s'ouvre pas au démarrage : chaque demande échoue sans rien écrire ailleurs, et la première qui l'ouvre reprend tout. */
    @Test
    void aBaseThatCannotOpenIsTriedAgain() throws Exception {
        File file = new File(dir.toFile(), "shmails.db");
        assertTrue(file.mkdir());
        DatabaseManager store = new DatabaseManager(dir.toFile());
        assertThrows(SQLException.class, store::initializeDatabase);
        assertThrows(SQLException.class, () -> store.load(A));
        assertThrows(SQLException.class, () -> store.insert(mail(B, "Bob", A, "perdu ?", 1)));

        assertTrue(file.delete());
        store.insert(mail(B, "Bob", A, "bonjour", 2));
        assertEquals(1, store.load(A).size());
        assertEquals("bonjour", store.load(A).getFirst().getMessage());
    }

    /** Tous les mails d'une base de la 1.7.0 sont gardés, au caractère près, dans la boîte et sans état. */
    @Test
    void everyMailOfAnOlderDatabaseSurvives() throws SQLException {
        Map<UUID, Mail> old = new HashMap<>();
        String[] texts = {"simple", "", "accents é à ç « » et émoji 🎁", "l'apostrophe '' et \"guillemets\"", "&kcodes &c%date% %message%",
            "x".repeat(256)};
        try (Connection c = open(); Statement s = c.createStatement()) {
            s.execute(OLD_TABLE);
            for (int i = 0; i < 114; i++) {
                Mail mail = mail(i % 3 == 0 ? A : B, i % 3 == 0 ? "Alice" : "Bob_du_33", i % 3 == 0 ? B : A, texts[i % texts.length], 1_700_000_000_000L + i);
                insertOld(c, mail);
                old.put(mail.getMailId(), mail);
            }
        }
        DatabaseManager db = new DatabaseManager(dir.toFile());
        DatabaseManager.Opened first = db.initializeDatabase();
        assertEquals(114, first.mails());
        assertEquals(6, first.addedColumns().size());
        // deuxième démarrage : rien ne change
        DatabaseManager.Opened second = db.initializeDatabase();
        assertEquals(114, second.mails());
        assertTrue(second.addedColumns().isEmpty());

        int seen = 0;
        for (UUID owner : List.of(A, B)) {
            for (Mail now : db.load(owner)) {
                Mail before = old.get(now.getMailId());
                assertEquals(before.getSenderUUID(), now.getSenderUUID());
                assertEquals(before.getSenderName(), now.getSenderName());
                assertEquals(before.getRecipientUUID(), now.getRecipientUUID());
                assertEquals(before.getMessage(), now.getMessage());
                assertEquals(before.getTimestamp(), now.getTimestamp());
                assertEquals("", now.getSubject());
                assertFalse(now.isArchived() || now.isIsland() || now.isReportOpen());
                assertEquals(0, now.getRepliedAt());
                seen++;
            }
        }
        assertEquals(114, seen);
        assertEquals(0, db.purge(System.currentTimeMillis()), "aucun ancien mail n'est pris pour une archive à effacer");
    }

    @Test
    void theIndexServesTheBox() throws SQLException {
        new DatabaseManager(dir.toFile()).initializeDatabase();
        try (Connection c = open(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("EXPLAIN QUERY PLAN SELECT * FROM player_mails_v2 WHERE recipient_uuid = 'x' ORDER BY timestamp DESC")) {
            StringBuilder plan = new StringBuilder();
            while (rs.next()) plan.append(rs.getString("detail")).append(' ');
            assertTrue(plan.toString().contains("idx_player_mails_v2_recipient"), plan.toString());
        }
    }

    @Test
    void insertLoadAndStates() throws SQLException {
        DatabaseManager db = new DatabaseManager(dir.toFile());
        db.initializeDatabase();
        Mail old = mail(B, "Bob", A, "premier", 1000);
        Mail recent = new Mail(UUID.randomUUID(), B, "Bob", A, "Objet &k", "texte &k tel quel", 2000, true, 0, 0, 0, 0);
        Mail other = mail(A, "Alice", B, "pour B", 1500);
        db.insert(old);
        db.insert(recent);
        db.insert(other);
        List<Mail> box = db.load(A);
        assertEquals(List.of(recent, old), box); // du plus récent au plus ancien
        assertEquals("texte &k tel quel", box.getFirst().getMessage());
        assertEquals("Objet &k", box.getFirst().getSubject());
        assertTrue(box.getFirst().isIsland());

        db.update(List.of(old.replied(5000).archived(6000), recent.reported(7000)));
        box = db.load(A);
        assertEquals(5000, box.get(1).getRepliedAt());
        assertEquals(6000, box.get(1).getArchivedAt());
        assertTrue(box.get(0).isReportOpen());
        assertEquals("texte &k tel quel", box.getFirst().getMessage(), "le texte ne change jamais");
        assertEquals(List.of(recent), db.openReports());
        db.update(List.of(recent.reported(7000).reportClosed(8000)));
        assertTrue(db.openReports().isEmpty());
        assertEquals(List.of(other), db.load(B));
        assertThrows(SQLException.class, () -> db.insert(other)); // même identifiant : jamais deux fois
    }

    /** Un état ne s'écrit que dans la boîte du destinataire du mail. */
    @Test
    void stateOnlyInTheOwnersBox() throws SQLException {
        DatabaseManager db = new DatabaseManager(dir.toFile());
        db.initializeDatabase();
        Mail forA = mail(B, "Bob", A, "pour A", 1000);
        db.insert(forA);
        db.update(List.of(new Mail(forA.getMailId(), B, "Bob", B, "", "autre boîte", 1000, false, 0, 9, 0, 0)));
        assertFalse(db.load(A).getFirst().isArchived());
    }

    /** L'effacement ne touche que les archives assez anciennes, jamais un mail de la boîte ni un signalement pas encore lu. */
    @Test
    void purgeErasesOnlyOldArchives() throws SQLException {
        DatabaseManager db = new DatabaseManager(dir.toFile());
        db.initializeDatabase();
        long limit = 100_000;
        Mail inBox = mail(B, "Bob", A, "dans la boîte depuis longtemps", 1);
        Mail recentArchive = mail(B, "Bob", A, "archivé hier", 2).archived(limit + 1);
        Mail oldArchive = mail(B, "Bob", A, "archivé il y a 30 jours", 3).archived(limit);
        Mail reported = mail(B, "Bob", A, "signalé, pas lu", 4).archived(10).reported(20);
        Mail readReport = mail(B, "Bob", A, "signalé, lu", 5).archived(10).reported(20).reportClosed(30);
        for (Mail mail : List.of(inBox, recentArchive, oldArchive, reported, readReport)) db.insert(mail);
        assertEquals(2, db.purge(limit));
        assertEquals(List.of(reported, recentArchive, inBox), db.load(A));
    }

    @Test
    void unreadableBoxIsAnErrorNotAnEmptyBox() throws SQLException {
        DatabaseManager db = new DatabaseManager(dir.toFile());
        db.initializeDatabase();
        try (Connection c = open(); Statement s = c.createStatement()) {
            s.execute("DROP TABLE player_mails_v2");
        }
        assertThrows(SQLException.class, () -> db.load(A));
    }

    /** Écritures et lectures sur le fil de stockage : une lecture demandée après une écriture la voit ; l'arrêt les attend toutes. */
    @Test
    void storageThreadKeepsOrderAndFinishesBeforeStop() throws SQLException {
        DatabaseManager db = new DatabaseManager(dir.toFile());
        db.initializeDatabase();
        StorageThread storage = new StorageThread("essai", Logger.getLogger("test"));
        List<Integer> seen = new CopyOnWriteArrayList<>();
        for (int i = 0; i < 200; i++) {
            Mail mail = mail(B, "Bob", A, "n" + i, i);
            storage.submit(() -> {
                try {
                    db.insert(mail);
                    seen.add(db.load(A).size());
                } catch (SQLException e) {
                    throw new IllegalStateException(e);
                }
            });
        }
        assertTrue(storage.stop(30));
        assertEquals(200, seen.size());
        assertEquals(101, seen.get(100)); // 0..100 écrits
        assertEquals(200, db.load(A).size());
    }
}
