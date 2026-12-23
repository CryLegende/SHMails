package org.Cry_Legende.sHMails.utils;

import org.Cry_Legende.sHIgnore.SHIgnoreAPI;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** /ignore appliqué aux mails écrits dans une fenêtre, comme à la commande /mail. */
class IgnoreLinkTest {

    private static final Logger LOG = Logger.getAnonymousLogger();
    private final UUID author = UUID.randomUUID();
    private final UUID recipient = UUID.randomUUID();

    @AfterEach
    void reset() {
        SHIgnoreAPI.IGNORES.clear();
    }

    private Player author(boolean staff) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "getUniqueId" -> author;
                case "hasPermission" -> staff && "shignore.bypass".equals(args[0]);
                default -> throw new UnsupportedOperationException(method.getName());
            });
    }

    @Test
    void bothDirectionsAreBlocked() {
        IgnoreLink link = new IgnoreLink(LOG, true);
        assertEquals(IgnoreLink.Block.NONE, link.check(author(false), recipient));
        SHIgnoreAPI.IGNORES.put(recipient, author);
        assertEquals(IgnoreLink.Block.BY_RECIPIENT, link.check(author(false), recipient));
        SHIgnoreAPI.IGNORES.clear();
        SHIgnoreAPI.IGNORES.put(author, recipient);
        assertEquals(IgnoreLink.Block.BY_AUTHOR, link.check(author(false), recipient));
    }

    @Test
    void staffAlwaysGetsThroughAndNobodyIsIgnoredWithoutThePlugin() {
        SHIgnoreAPI.IGNORES.put(recipient, author);
        assertEquals(IgnoreLink.Block.NONE, new IgnoreLink(LOG, true).check(author(true), recipient));
        assertEquals(IgnoreLink.Block.NONE, new IgnoreLink(LOG, false).check(author(false), recipient));
    }
}
