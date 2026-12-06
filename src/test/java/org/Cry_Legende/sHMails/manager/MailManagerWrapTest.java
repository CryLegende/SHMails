package org.Cry_Legende.sHMails.manager;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Le découpage du texte d'un mail en lignes de description ne change pas (regex compilée une fois). */
class MailManagerWrapTest {

    /** Découpage de la 1.3.0, recopié tel quel. */
    private static List<String> reference(String message, int maxLength) {
        List<String> loreLines = new ArrayList<>();
        StringBuilder currentLine = new StringBuilder();
        String[] words = message.split(" (?=([^\"]*\"[^\"]*\")*[^\"]*$)");
        for (String word : words) {
            if (currentLine.length() + word.length() + (currentLine.length() > 0 ? 1 : 0) > maxLength) {
                if (currentLine.length() > 0) loreLines.add(currentLine.toString());
                currentLine = new StringBuilder(word);
                while (currentLine.length() > maxLength) {
                    loreLines.add(currentLine.substring(0, maxLength));
                    currentLine = new StringBuilder(currentLine.substring(maxLength));
                }
            } else {
                if (currentLine.length() > 0) {
                    currentLine.append(" ");
                }
                currentLine.append(word);
            }
        }
        if (currentLine.length() > 0) {
            loreLines.add(currentLine.toString());
        }
        return loreLines;
    }

    @Test
    void sameLinesAsBefore() {
        Random random = new Random(7);
        String alphabet = "abcdefghij   \"\"&é,.!";
        for (int n = 0; n < 20_000; n++) {
            StringBuilder text = new StringBuilder();
            int length = 1 + random.nextInt(256);
            for (int i = 0; i < length; i++) {
                text.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            int max = 5 + random.nextInt(40);
            assertEquals(reference(text.toString(), max), MailManager.wrap(text.toString(), max), text.toString());
        }
    }

    @Test
    void sameLinesAsBeforeWithoutQuotes() {
        Random random = new Random(11);
        String alphabet = "abcdefghij    &é,.!";
        for (int n = 0; n < 20_000; n++) {
            StringBuilder text = new StringBuilder();
            int length = 1 + random.nextInt(256);
            for (int i = 0; i < length; i++) {
                text.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            int max = 5 + random.nextInt(40);
            assertEquals(reference(text.toString(), max), MailManager.wrap(text.toString(), max), text.toString());
        }
    }

    @Test
    void longWordIsCut() {
        assertEquals(List.of("abcde", "fghij", "k"), MailManager.wrap("abcdefghijk", 5));
        assertEquals(List.of("salut toi,", "ça va ?"), MailManager.wrap("salut toi, ça va ?", 10));
    }
}
