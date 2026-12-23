package org.Cry_Legende.sHMails.manager;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SendLimiterTest {

    private static final UUID P = UUID.randomUUID();
    private static final long HOUR = 3_600_000L;

    @Test
    void waitsBetweenTwoSends() {
        SendLimiter limiter = new SendLimiter();
        assertEquals(0, limiter.acquire(P, 10_000, 3_000, 0, HOUR));
        assertEquals(3_000, limiter.acquire(P, 10_000, 3_000, 0, HOUR), "deux envois dans la même milliseconde : un seul passe");
        assertEquals(1_000, limiter.timeLeft(P, 12_000, 3_000, 0, HOUR));
        assertEquals(0, limiter.acquire(P, 13_000, 3_000, 0, HOUR));
        assertEquals(0, limiter.acquire(UUID.randomUUID(), 13_000, 3_000, 0, HOUR), "chaque joueur a son délai");
    }

    @Test
    void noMoreThanTheMaximumOverAnHour() {
        SendLimiter limiter = new SendLimiter();
        for (int i = 0; i < 30; i++) {
            assertEquals(0, limiter.acquire(P, i * 10_000L, 3_000, 30, HOUR));
        }
        assertEquals(HOUR - 300_000, limiter.acquire(P, 300_000, 3_000, 30, HOUR), "le 31e attend que le premier ait une heure");
        assertEquals(0, limiter.acquire(P, HOUR, 3_000, 30, HOUR));
    }

    @Test
    void aSendThatDidNotLeaveIsGivenBack() {
        SendLimiter limiter = new SendLimiter();
        limiter.acquire(P, 1_000, 3_000, 0, HOUR);
        limiter.release(P, 1_000);
        assertEquals(0, limiter.acquire(P, 1_001, 3_000, 0, HOUR));
    }

    @Test
    void zeroMeansNoLimit() {
        SendLimiter limiter = new SendLimiter();
        for (int i = 0; i < 100; i++) {
            assertEquals(0, limiter.acquire(P, 5, 0, 0, HOUR));
        }
        limiter.forget(6);
        assertEquals(0, limiter.timeLeft(P, 7, 3_000, 1, HOUR), "oublié : plus rien à attendre");
    }
}
