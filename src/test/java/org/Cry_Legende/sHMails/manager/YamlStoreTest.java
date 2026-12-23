package org.Cry_Legende.sHMails.manager;

import org.Cry_Legende.sHMails.model.Mail;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Stockage en fichiers (storage_type: yaml) : même contrat que la base. */
class YamlStoreTest {

    @TempDir
    Path dir;

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();

    private YamlStore store() throws IOException {
        Files.createDirectories(dir.resolve("data"));
        return new YamlStore(dir.toFile(), Logger.getLogger("test"));
    }

    @Test
    void readsAFileOfAnOlderVersionThenKeepsItsMails() throws IOException {
        YamlStore store = store();
        UUID id = UUID.randomUUID();
        Files.writeString(dir.resolve("data").resolve(A + ".yml"), "mails:\n  " + id + ":\n    senderUUID: " + B
            + "\n    senderName: Bob\n    message: 'ancien texte'\n    timestamp: 1000\n");
        assertEquals("ancien texte", store.load(A).getFirst().getMessage());
        Mail recent = new Mail(UUID.randomUUID(), B, "Bob", A, "Objet", "nouveau", 2000, true, 0, 0, 0, 0);
        store.insert(recent);
        List<Mail> box = store.load(A);
        assertEquals(2, box.size());
        assertEquals("Objet", box.getFirst().getSubject());
        assertTrue(box.getFirst().isIsland());

        store.update(List.of(box.get(1).archived(50), recent.reported(60)));
        assertEquals(List.of(recent), store.openReports());
        assertEquals(1, store.purge(50));
        assertEquals(List.of(recent), store.load(A));
    }

    /** Un fichier abîmé est une erreur : un nouveau mail ne doit pas écraser ce qu'il contenait. */
    @Test
    void aBrokenFileIsNeverOverwritten() throws IOException {
        YamlStore store = store();
        Path file = dir.resolve("data").resolve(A + ".yml");
        Files.writeString(file, "mails: [oups\n  : {");
        assertThrows(IOException.class, () -> store.insert(new Mail(B, "Bob", A, "", "texte", false)));
        assertEquals("mails: [oups\n  : {", Files.readString(file));
    }
}
