package org.Cry_Legende.sHIgnore;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Fausse API de SHIgnore pour les tests : même nom, même méthode et même signature que la vraie. */
public final class SHIgnoreAPI {

    public static final Map<UUID, UUID> IGNORES = new ConcurrentHashMap<>();

    private SHIgnoreAPI() {
    }

    public static boolean ignore(UUID joueur, UUID cible) {
        return cible.equals(IGNORES.get(joueur));
    }
}
