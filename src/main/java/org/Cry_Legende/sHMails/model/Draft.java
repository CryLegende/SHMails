package org.Cry_Legende.sHMails.model;

/** Mail prêt à partir : son objet (vide s'il n'en a pas), son texte et ce qui l'a fait écrire. */
public record Draft(String subject, String text, Kind kind) {

    /** Longueur d'un message de chat Minecraft : la limite d'un mail, objet compris. */
    public static final int MAX_LENGTH = 256;

    public enum Kind {
        /** Écrit à un joueur. */
        MAIL,
        /** Réponse à un mail reçu. */
        REPLY,
        /** Le même mail à tous les membres d'une île. */
        ISLAND
    }

    /** Tout ce que l'auteur a écrit, tel que le lisent la modération et les espions : l'objet, puis le texte. */
    public String full() {
        return subject.isEmpty() ? text : subject + " : " + text;
    }

    /** Mêmes caractères que le chat de Minecraft : ni § ni caractère de contrôle. */
    public static boolean isAllowed(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < ' ' || c == '§' || c == 127) {
                return false;
            }
        }
        return true;
    }
}
