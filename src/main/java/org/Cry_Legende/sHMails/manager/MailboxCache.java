package org.Cry_Legende.sHMails.manager;

import org.Cry_Legende.sHMails.model.Mail;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Boîtes aux lettres en mémoire (stockage local), archives comprises. La mémoire fait foi : chaque modification y passe
 * puis part au fil de stockage.
 * <p>
 * Les listes ne sont modifiées que sur le fil principal. Les tables elles-mêmes sont concurrentes : un départ de joueur
 * peut retirer sa boîte depuis un fil de monde.
 * <p>
 * Chaque écriture d'une boîte augmente sa version. Une boîte lue sur le fil de stockage n'est mise en mémoire que si
 * sa version n'a pas bougé depuis la demande de lecture : sinon la lecture a pu passer avant une écriture et la boîte
 * doit être relue (voir {@link #install}).
 */
final class MailboxCache {

    private final Map<UUID, List<Mail>> boxes = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> versions = new ConcurrentHashMap<>();

    /** Boîte en mémoire, ou une liste vide non modifiable si elle n'est pas chargée. */
    List<Mail> get(UUID uuid) {
        List<Mail> box = boxes.get(uuid);
        return box != null ? box : Collections.emptyList();
    }

    /** Boîte en mémoire, ou null si elle n'est pas chargée. */
    List<Mail> box(UUID uuid) {
        return boxes.get(uuid);
    }

    boolean contains(UUID uuid) {
        return boxes.containsKey(uuid);
    }

    /** Propriétaires des boîtes en mémoire. */
    List<UUID> owners() {
        return List.copyOf(boxes.keySet());
    }

    int version(UUID uuid) {
        return versions.getOrDefault(uuid, 0);
    }

    /** À appeler à chaque écriture d'une boîte, qu'elle soit en mémoire ou non. */
    void changed(UUID uuid) {
        versions.merge(uuid, 1, Integer::sum);
    }

    /**
     * Met en mémoire une boîte lue sur le fil de stockage.
     *
     * @param requestedVersion version de la boîte au moment où la lecture a été demandée
     * @return la boîte en mémoire (celle qui y était déjà, sinon celle qui vient d'être lue), ou null si la boîte a été
     *         écrite depuis la demande : la lecture est peut-être passée avant cette écriture, il faut la refaire
     */
    List<Mail> install(UUID uuid, List<Mail> loaded, int requestedVersion) {
        List<Mail> current = boxes.get(uuid);
        if (current != null) {
            return current;
        }
        if (version(uuid) != requestedVersion) {
            return null;
        }
        List<Mail> fresh = new ArrayList<>(loaded);
        List<Mail> previous = boxes.putIfAbsent(uuid, fresh);
        return previous != null ? previous : fresh;
    }

    void remove(UUID uuid) {
        boxes.remove(uuid);
    }
}
