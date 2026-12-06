package org.Cry_Legende.sHMails.manager;

import org.Cry_Legende.sHMails.model.Mail;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseManagerTest {

    @TempDir
    Path dir;

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();

    private Connection open() throws SQLException {
        return DriverManager.getConnection("jdbc:sqlite:" + new File(dir.toFile(), "shmails.db").getAbsolutePath());
    }

    @Test
    void existingDatabaseKeepsItsMailsAndGetsTheIndex() throws SQLException {
        // base créée par la 1.3.0 : même table, sans index
        try (Connection c = open(); Statement s = c.createStatement()) {
            s.execute("CREATE TABLE player_mails_v2 (mail_id TEXT PRIMARY KEY NOT NULL, recipient_uuid TEXT NOT NULL, "
                + "sender_uuid TEXT NOT NULL, sender_name TEXT NOT NULL, message TEXT NOT NULL, timestamp INTEGER NOT NULL )");
            s.execute("INSERT INTO player_mails_v2 VALUES ('" + UUID.randomUUID() + "', '" + A + "', '" + B + "', 'Bob', 'ancien', 1000)");
        }
        DatabaseManager db = new DatabaseManager(dir.toFile());
        db.initializeDatabase();
        db.initializeDatabase(); // deuxième démarrage : rien ne change
        List<Mail> box = db.loadMailsForPlayer(A);
        assertEquals(1, box.size());
        assertEquals("ancien", box.getFirst().getMessage());
        try (Connection c = open(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("EXPLAIN QUERY PLAN SELECT * FROM player_mails_v2 WHERE recipient_uuid = 'x' ORDER BY timestamp DESC")) {
            StringBuilder plan = new StringBuilder();
            while (rs.next()) plan.append(rs.getString("detail")).append(' ');
            assertTrue(plan.toString().contains("idx_player_mails_v2_recipient"), plan.toString());
        }
    }

    @Test
    void insertLoadDelete() throws SQLException {
        DatabaseManager db = new DatabaseManager(dir.toFile());
        db.initializeDatabase();
        Mail old = new Mail(UUID.randomUUID(), B, "Bob", A, "premier", 1000);
        Mail recent = new Mail(UUID.randomUUID(), B, "Bob", A, "texte &k tel quel", 2000);
        Mail other = new Mail(UUID.randomUUID(), A, "Alice", B, "pour B", 1500);
        db.insertMail(old);
        db.insertMail(recent);
        db.insertMail(other);
        List<Mail> box = db.loadMailsForPlayer(A);
        assertEquals(List.of(recent, old), box); // du plus récent au plus ancien
        assertEquals("texte &k tel quel", box.getFirst().getMessage());
        assertEquals(3, db.loadAllMails().size());
        db.deleteMail(A, old.getMailId());
        assertEquals(List.of(recent), db.loadMailsForPlayer(A));
        db.deleteAllMailsForPlayer(A);
        assertTrue(db.loadMailsForPlayer(A).isEmpty());
        assertEquals(List.of(other), db.loadMailsForPlayer(B));
        assertThrows(SQLException.class, () -> db.insertMail(other)); // même identifiant : jamais deux fois
    }

    /**
     * Réponse d'un admin depuis la boîte d'un joueur : le mail d'origine est retiré de la boîte de l'admin, qui ne le
     * contient pas. Hors mémoire (admin parti, ou boîte jamais lue depuis un rechargement), la base ne doit rien perdre.
     */
    @Test
    void deleteOnlyFromTheOwnersBox() throws SQLException {
        DatabaseManager db = new DatabaseManager(dir.toFile());
        db.initializeDatabase();
        Mail forA = new Mail(UUID.randomUUID(), B, "Bob", A, "pour A", 1000);
        db.insertMail(forA);
        db.deleteMail(B, forA.getMailId());
        assertEquals(List.of(forA), db.loadMailsForPlayer(A));
        db.deleteMail(A, forA.getMailId());
        assertTrue(db.loadMailsForPlayer(A).isEmpty());
    }

    @Test
    void unreadableBoxIsAnErrorNotAnEmptyBox() throws SQLException {
        DatabaseManager db = new DatabaseManager(dir.toFile());
        db.initializeDatabase();
        try (Connection c = open(); Statement s = c.createStatement()) {
            s.execute("DROP TABLE player_mails_v2");
        }
        assertThrows(SQLException.class, () -> db.loadMailsForPlayer(A));
    }

    /** Écritures et lectures sur le fil de stockage : une lecture demandée après une écriture la voit ; l'arrêt les attend toutes. */
    @Test
    void storageThreadKeepsOrderAndFinishesBeforeStop() throws SQLException {
        DatabaseManager db = new DatabaseManager(dir.toFile());
        db.initializeDatabase();
        StorageThread storage = new StorageThread("essai", Logger.getLogger("test"));
        List<Integer> seen = new CopyOnWriteArrayList<>();
        for (int i = 0; i < 200; i++) {
            Mail mail = new Mail(UUID.randomUUID(), B, "Bob", A, "n" + i, i);
            storage.submit(() -> {
                try {
                    db.insertMail(mail);
                    seen.add(db.loadMailsForPlayer(A).size());
                } catch (SQLException e) {
                    throw new IllegalStateException(e);
                }
            });
            if (i == 100) {
                storage.submit(() -> {
                    try {
                        db.deleteAllMailsForPlayer(A);
                    } catch (SQLException e) {
                        throw new IllegalStateException(e);
                    }
                });
            }
        }
        assertTrue(storage.stop(30));
        assertEquals(200, seen.size());
        assertEquals(101, seen.get(100)); // 0..100 écrits
        assertEquals(1, seen.get(101));   // vidée après le 101e, puis un de plus
        assertEquals(99, db.loadMailsForPlayer(A).size()); // 101..199 après le vidage
    }
}
