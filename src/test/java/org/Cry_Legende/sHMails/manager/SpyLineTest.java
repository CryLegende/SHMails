package org.Cry_Legende.sHMails.manager;

import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SpyLineTest {

    /** Joueur en ligne réduit à ce que l'espionnage lit : droits et messages reçus. */
    private static Player player(boolean spyPermission, List<String> received) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "isOnline" -> true;
                case "hasPermission" -> spyPermission && MailManager.SPY_PERMISSION.equals(args[0]);
                case "sendMessage" -> {
                    received.add((String) args[0]);
                    yield null;
                }
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> throw new UnsupportedOperationException(method.getName());
            });
    }

    /**
     * L'espionnage reste allumé d'une connexion à l'autre : un admin qui a perdu shmails.admin.spy entre-temps (et ne
     * peut donc plus le couper) ne doit plus recevoir les mails des joueurs.
     */
    @Test
    void onlySpiesWhoStillHaveTheRightReadMails() {
        UUID staff = UUID.randomUUID();
        UUID demoted = UUID.randomUUID();
        UUID offline = UUID.randomUUID();
        List<String> staffReceived = new CopyOnWriteArrayList<>();
        List<String> demotedReceived = new CopyOnWriteArrayList<>();
        Map<UUID, Player> online = new HashMap<>();
        online.put(staff, player(true, staffReceived));
        online.put(demoted, player(false, demotedReceived));
        Set<UUID> spies = new LinkedHashSet<>(List.of(staff, demoted, offline));

        MailManager.tellSpies(spies, online::get, "[Mail SPY] A > B » texte");

        assertEquals(List.of("[Mail SPY] A > B » texte"), staffReceived);
        assertEquals(List.of(), demotedReceived);
    }
}
