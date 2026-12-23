package org.Cry_Legende.sHMails.manager;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Anti-abus : un délai entre deux envois et un nombre d'envois au plus sur une durée, pour chaque joueur. Un envoi se
 * réserve avant de partir, pour que deux demandes arrivées ensemble ne passent pas toutes les deux ; il est rendu si rien
 * n'a été remis.
 */
final class SendLimiter {

    private final Map<UUID, ArrayDeque<Long>> sent = new HashMap<>();

    /**
     * Réserve un envoi à cette date.
     *
     * @param cooldown temps minimal depuis le dernier envoi, en millisecondes (0 : aucun)
     * @param max      envois au plus sur la durée {@code window} (0 : pas de limite)
     * @return 0 si l'envoi est permis (et réservé), sinon le temps à attendre en millisecondes
     */
    synchronized long acquire(UUID player, long now, long cooldown, int max, long window) {
        long wait = timeLeft(player, now, cooldown, max, window);
        if (wait == 0) {
            sent.computeIfAbsent(player, id -> new ArrayDeque<>()).addLast(now);
        }
        return wait;
    }

    /** Temps à attendre avant le prochain envoi, sans rien réserver ; 0 s'il est permis. */
    synchronized long timeLeft(UUID player, long now, long cooldown, int max, long window) {
        ArrayDeque<Long> times = sent.get(player);
        if (times == null) {
            return 0;
        }
        while (!times.isEmpty() && times.peekFirst() <= now - Math.max(window, cooldown)) {
            times.pollFirst();
        }
        long wait = 0;
        if (cooldown > 0 && !times.isEmpty()) {
            wait = times.peekLast() + cooldown - now;
        }
        if (max > 0 && times.size() >= max) {
            wait = Math.max(wait, times.peekFirst() + window - now);
        }
        return Math.max(0, wait);
    }

    /** Rend un envoi réservé à cette date et qui n'est pas parti. */
    synchronized void release(UUID player, long reservedAt) {
        ArrayDeque<Long> times = sent.get(player);
        if (times != null) {
            times.removeLastOccurrence(reservedAt);
        }
    }

    /** Oublie les joueurs qui n'ont rien envoyé depuis cette date. */
    synchronized void forget(long before) {
        sent.values().removeIf(times -> times.isEmpty() || times.peekLast() < before);
    }
}
