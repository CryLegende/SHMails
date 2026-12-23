package org.Cry_Legende.sHMails.dialog;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MailDialogsTest {

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    /** Le texte d'un joueur s'affiche tel quel : ni couleur, ni variable. */
    @Test
    void thePlayersTextIsNeverInterpreted() {
        Component line = MailDialogs.render("&7De &c%sender%&7 : &f%message% %inconnu%", Map.of(
            "sender", Component.text("Bob"), "message", Component.text("&ktriche %sender% %message% §c")));
        assertEquals("De Bob : &ktriche %sender% %message% §c %inconnu%", plain(line));
    }

    @Test
    void lineBreaksBecomeSpaces() {
        assertEquals("a b c", MailDialogs.clean("  a\nb\r\n\tc \n"));
        assertEquals("", MailDialogs.clean(null));
    }
}
