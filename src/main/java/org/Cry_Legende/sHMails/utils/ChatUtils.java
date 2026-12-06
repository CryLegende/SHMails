package org.Cry_Legende.sHMails.utils;

public final class ChatUtils {

    private static final char SECTION = '§';
    private static final String CODES = "0123456789AaBbCcDdEeFfKkLlMmNnOoRrXx";

    private ChatUtils() {
    }

    /**
     * Codes couleur {@code &} → {@code §}, comme l'ancien ChatColor.translateAlternateColorCodes : seul un {@code &}
     * suivi d'un code valide est traduit (code mis en minuscule), le reste est laissé tel quel.
     */
    public static String color(String message) {
        if (message == null) {
            return "";
        }
        int first = message.indexOf('&');
        if (first < 0) {
            return message;
        }
        char[] chars = message.toCharArray();
        for (int i = first; i < chars.length - 1; i++) {
            if (chars[i] == '&' && CODES.indexOf(chars[i + 1]) >= 0) {
                chars[i] = SECTION;
                chars[i + 1] = Character.toLowerCase(chars[i + 1]);
            }
        }
        return new String(chars);
    }
}
