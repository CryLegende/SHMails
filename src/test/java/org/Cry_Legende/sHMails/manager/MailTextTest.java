package org.Cry_Legende.sHMails.manager;

import org.Cry_Legende.sHMails.model.Draft;
import org.Cry_Legende.sHMails.model.Recipient;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MailTextTest {

    private static final long DAY = 86_400_000L;

    @Test
    void aReportCommandNeverReadsThePlayersTextAsAVariable() {
        String command = MailManager.fill("mod alerte %signaleur% signale %auteur% : %message% %inconnu%",
            Map.of("signaleur", "Bob", "auteur", "%message%", "message", "tu es %auteur% $1 \\"));
        assertEquals("mod alerte Bob signale %message% : tu es %auteur% $1 \\ %inconnu%", command);
    }

    @Test
    void colorCodesOfAPlayerAreShownAsTyped() {
        String plain = MailManager.plain("&cRouge &l&kcache &#FF0000 & seul &z");
        assertFalse(plain.matches(".*&[0-9a-fA-FkKlLmMnNoOrRxX#].*"), plain);
        assertEquals("&cRouge &l&kcache &#FF0000 & seul &z", plain.replace("\u200c", ""));
    }

    @Test
    void daysLeftBeforeAnArchiveIsErased() {
        assertEquals(30, MailManager.daysLeft(0, 30, 0));
        assertEquals(30, MailManager.daysLeft(0, 30, 1));
        assertEquals(29, MailManager.daysLeft(0, 30, DAY));
        assertEquals(1, MailManager.daysLeft(0, 30, 30 * DAY - 1));
        assertEquals(1, MailManager.daysLeft(0, 30, 31 * DAY), "effacé à l'heure suivante : jamais zéro ni négatif");
    }

    @Test
    void moderationReadsTheSubjectToo() {
        assertEquals("texte", new Draft("", "texte", Draft.Kind.MAIL).full());
        assertEquals("objet : texte", new Draft("objet", "texte", Draft.Kind.ISLAND).full());
        assertTrue(Draft.isAllowed("é « ok » 🎁"));
        assertFalse(Draft.isAllowed("a\u00a7cb"));
        assertFalse(Draft.isAllowed("a\nb"));
    }

    @Test
    void islandMembersComeFirstThenOnlinePlayersByName() {
        List<GUIManager.Contact> contacts = new ArrayList<>(List.of(
            contact("zoe", false, true), contact("Alice", false, true), contact("Absent", true, false),
            contact("Yann", true, true), contact("bob", true, true)));
        GUIManager.sort(contacts);
        assertEquals(List.of("bob", "Yann", "Absent", "Alice", "zoe"), contacts.stream().map(c -> c.recipient().name()).toList());
    }

    @Test
    void pageCount() {
        assertEquals(1, GUIManager.pages(0, 15));
        assertEquals(1, GUIManager.pages(15, 15));
        assertEquals(2, GUIManager.pages(16, 15));
        assertEquals(1, GUIManager.pages(5, 0));
    }

    private static GUIManager.Contact contact(String name, boolean member, boolean online) {
        return new GUIManager.Contact(new Recipient(UUID.randomUUID(), name), member, online);
    }
}
