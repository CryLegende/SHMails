package org.Cry_Legende.sHMails.utils;

import litebans.api.Database;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Le mute de LiteBans vu par les mails. */
class LiteBansMutesTest {

    private static final Logger LOG = Logger.getAnonymousLogger();
    private final UUID player = UUID.randomUUID();

    @AfterEach
    void reset() {
        Database.MUTED.clear();
        Database.broken = false;
    }

    @Test
    void unJoueurMuetEstReconnu() {
        LiteBansMutes mutes = new LiteBansMutes(LOG, true);
        assertTrue(mutes.active());
        assertFalse(mutes.isMuted(player, "127.0.0.1"));
        Database.MUTED.add(player);
        assertTrue(mutes.isMuted(player, "127.0.0.1"));
        assertTrue(mutes.isMuted(player, null));
    }

    @Test
    void sansLiteBansPersonneNestMuet() {
        Database.MUTED.add(player);
        LiteBansMutes mutes = new LiteBansMutes(LOG, false);
        assertFalse(mutes.active());
        assertFalse(mutes.isMuted(player, "127.0.0.1"));
    }

    @Test
    void uneBaseInjoignableNeBloquePasLesMails() {
        LOG.setUseParentHandlers(false);
        Database.broken = true;
        assertFalse(new LiteBansMutes(LOG, true).isMuted(player, "127.0.0.1"));
    }
}
