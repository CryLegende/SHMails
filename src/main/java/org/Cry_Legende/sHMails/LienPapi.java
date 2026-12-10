package org.Cry_Legende.sHMails;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import org.Cry_Legende.sHMails.manager.MailManager;

/** Seule classe qui touche à PlaceholderAPI : sans lui elle n'est jamais chargée. */
final class LienPapi {

    private LienPapi() {
    }

    /** Déclare %shmails_espion% ; rend de quoi le retirer à l'arrêt. */
    static Runnable enregistrer(SHMails plugin) {
        Extension extension = new Extension(plugin);
        extension.register();
        return extension::unregister;
    }

    private static final class Extension extends PlaceholderExpansion {

        private final SHMails plugin;

        Extension(SHMails plugin) {
            this.plugin = plugin;
        }

        @Override
        public @NotNull String getIdentifier() {
            return "shmails";
        }

        @Override
        public @NotNull String getAuthor() {
            return "Cry_Legende";
        }

        @Override
        public @NotNull String getVersion() {
            return plugin.getPluginMeta().getVersion();
        }

        @Override
        public boolean persist() {
            return true;
        }

        @Override
        public String onRequest(OfflinePlayer joueur, @NotNull String params) {
            if (!params.equalsIgnoreCase("espion")) {
                return null;
            }
            Player enLigne = joueur == null ? null : joueur.getPlayer();
            boolean espion = enLigne != null && plugin.isSpying(enLigne.getUniqueId()) && enLigne.hasPermission(MailManager.SPY_PERMISSION);
            return espion ? "oui" : "non";
        }
    }
}
