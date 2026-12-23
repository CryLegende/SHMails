package org.Cry_Legende.sHMails.manager;

import org.Cry_Legende.sHMails.model.Mail;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MailboxCacheTest {

    private static final UUID OWNER = UUID.randomUUID();

    private static Mail mail(String text) {
        return new Mail(UUID.randomUUID(), "Expediteur", OWNER, "", text, false);
    }

    @Test
    void readInstalledWhenNothingChanged() {
        MailboxCache cache = new MailboxCache();
        int version = cache.version(OWNER);
        List<Mail> box = cache.install(OWNER, List.of(mail("a")), version);
        assertEquals(1, box.size());
        assertSame(box, cache.box(OWNER));
        box.add(mail("b")); // la boîte installée est modifiable (copie de la lecture)
        assertEquals(2, cache.get(OWNER).size());
    }

    @Test
    void readRefusedWhenBoxWrittenMeanwhile() {
        MailboxCache cache = new MailboxCache();
        int version = cache.version(OWNER);
        // lecture demandée, puis un mail supprimé hors mémoire avant le retour de la lecture
        cache.changed(OWNER);
        assertNull(cache.install(OWNER, List.of(mail("supprimé entre-temps")), version));
        assertTrue(!cache.contains(OWNER));
        // relue après l'écriture : acceptée
        assertEquals(0, cache.install(OWNER, List.of(), cache.version(OWNER)).size());
    }

    @Test
    void boxInMemoryWinsOverALateRead() {
        MailboxCache cache = new MailboxCache();
        List<Mail> current = cache.install(OWNER, List.of(mail("a")), 0);
        current.add(mail("reçu en mémoire"));
        cache.changed(OWNER);
        // une lecture plus ancienne revient : la mémoire fait foi, elle n'est pas écrasée
        List<Mail> after = cache.install(OWNER, List.of(mail("a")), 0);
        assertSame(current, after);
        assertEquals(2, after.size());
    }

    @Test
    void releasedBoxThenStaleReadIsRefused() {
        MailboxCache cache = new MailboxCache();
        int before = cache.version(OWNER);
        List<Mail> box = cache.install(OWNER, List.of(mail("a")), before);
        box.clear();
        cache.changed(OWNER); // vidée, écriture partie au stockage
        cache.remove(OWNER);  // joueur parti
        // une lecture demandée avant le vidage revient avec l'ancien contenu : refusée
        assertNull(cache.install(OWNER, List.of(mail("a")), before));
    }

    @Test
    void unloadedBoxIsEmptyAndReadOnly() {
        MailboxCache cache = new MailboxCache();
        assertTrue(cache.get(OWNER).isEmpty());
        assertNull(cache.box(OWNER));
        assertThrows(UnsupportedOperationException.class, () -> cache.get(OWNER).add(mail("x")));
    }
}
