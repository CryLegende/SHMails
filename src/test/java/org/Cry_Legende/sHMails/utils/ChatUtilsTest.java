package org.Cry_Legende.sHMails.utils;

import org.bukkit.ChatColor;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Les codes couleur sont traduits exactement comme l'ancien ChatColor.translateAlternateColorCodes. */
class ChatUtilsTest {

    @SuppressWarnings("deprecation")
    private static String reference(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    @Test
    void sameAsChatColorOnConfigTexts() {
        for (String text : List.of("", "&", "&&", "&&a", "a&", "&7&l« &e&lSH &8&l» &7Vous n'avez aucun mail.",
                "&8&lMenu &8| Mails (%page%/%max_pages%)", "&4ᴀᴄᴛɪᴏɴ ɪʀʀᴇᴠᴇʀѕɪʙʟᴇ.", "&x&F&F&0&0&A&Atexte",
                "Tom & Jerry", "&z&q&g", "&A&B&K&R", "  &f%line%", "sans code", "&5[&dMail SPY&5] &d%sender%")) {
            assertEquals(reference(text), ChatUtils.color(text), text);
        }
    }

    @Test
    void sameAsChatColorOnRandomTexts() {
        Random random = new Random(42);
        String alphabet = "&&&&abcdefklmnorxzABCKLR0123456789 §é«»%";
        for (int n = 0; n < 20_000; n++) {
            StringBuilder text = new StringBuilder();
            int length = random.nextInt(24);
            for (int i = 0; i < length; i++) {
                text.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            assertEquals(reference(text.toString()), ChatUtils.color(text.toString()), text.toString());
        }
    }

    @Test
    void nullGivesEmptyText() {
        assertEquals("", ChatUtils.color(null));
    }
}
