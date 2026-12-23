package litebans.api;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Fausse API de LiteBans pour les tests : mêmes nom, méthodes et signatures que la vraie. */
public class Database {

    public static final Set<UUID> MUTED = ConcurrentHashMap.newKeySet();
    public static volatile boolean broken;
    private static final Database INSTANCE = new Database();

    public static Database get() {
        return INSTANCE;
    }

    public boolean isPlayerMuted(UUID uuid, String ip) {
        if (broken) throw new IllegalStateException("base injoignable");
        return MUTED.contains(uuid);
    }
}
