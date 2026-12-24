package org.Cry_Legende.sHMails.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatPromptTest {

    /** Une heure après avoir ouvert un mail, une ligne de chat ne doit plus partir en réponse. */
    @Test
    void anOldPromptNoLongerTakesTheChatLine() {
        ChatPrompt prompt = new ChatPrompt(text -> { }, 300_000);
        assertFalse(prompt.isExpired(299_999));
        assertFalse(prompt.isExpired(300_000));
        assertTrue(prompt.isExpired(3_600_000));
    }
}
