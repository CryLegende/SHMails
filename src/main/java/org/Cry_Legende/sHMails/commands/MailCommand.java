package org.Cry_Legende.sHMails.commands;

import java.util.function.Function;
import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.sHMails.manager.ConfigManager;
import org.Cry_Legende.sHMails.model.Draft;
import org.Cry_Legende.sHMails.model.Recipient;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** /mail : sa boîte ; /mail &lt;joueur&gt; : la fenêtre pour lui écrire ; /mail &lt;joueur&gt; &lt;message&gt; : le mail part tout de suite. */
public class MailCommand implements CommandExecutor, TabCompleter {

    private final SHMails plugin;
    private final ConfigManager configManager;

    public MailCommand(SHMails plugin) {
        this.plugin = plugin;
        this.configManager = plugin.getConfigManager();
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            configManager.send(sender, "must_be_player");
            return true;
        }
        if (!player.hasPermission(args.length == 0 ? "shmails.use" : "shmails.send")) {
            return refuse(player, "no_permission");
        }
        if (args.length == 0) {
            configManager.send(player, "mail_open_gui");
            plugin.getGuiManager().openBox(player, player.getUniqueId(), 1);
            return true;
        }

        OfflinePlayer target = player(args[0]);
        if (!target.isOnline() && !target.hasPlayedBefore()) {
            return refuse(player, "player_not_found", "%player%", args[0]);
        }
        if (target.getUniqueId().equals(player.getUniqueId())) {
            return refuse(player, "cannot_mail_self");
        }
        Recipient recipient = new Recipient(target.getUniqueId(), target.getName() != null ? target.getName() : args[0]);
        if (args.length == 1) {
            if (!plugin.getMailManager().isRefused(player, recipient)) {
                plugin.getMailDialogs().compose(player, recipient);
            }
            return true;
        }
        String text = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
        if (text.length() > Draft.MAX_LENGTH) {
            return refuse(player, "mail_too_long", "%max%", String.valueOf(Draft.MAX_LENGTH));
        }
        // Succès, refus et sons sont donnés par MailManager une fois le mail remis
        plugin.getMailManager().send(player, List.of(recipient), new Draft("", text, Draft.Kind.MAIL), null);
        return true;
    }

    private boolean refuse(Player player, String message, String... replacements) {
        configManager.send(player, message, replacements);
        configManager.playSound(player, "action_error");
        return true;
    }

    /**
     * Joueur désigné par un pseudo tapé. Les UUID hors ligne dépendent des majuscules : joueur connecté à ce nom, sinon
     * joueur déjà venu (majuscules ignorées dans les deux cas), sinon le nom tel qu'il est tapé.
     */
    @SuppressWarnings("deprecation")
    public static OfflinePlayer player(String nom) {
        return premier(nom, Bukkit::getPlayerExact, Bukkit::getOfflinePlayerIfCached, Bukkit::getOfflinePlayer);
    }

    /** Première source qui connaît le nom ; la dernière répond toujours. */
    static <T> T premier(String nom, Function<String, ? extends T> connecte, Function<String, ? extends T> dejaVenu,
                         Function<String, ? extends T> tape) {
        T joueur = connecte.apply(nom);
        if (joueur == null) joueur = dejaVenu.apply(nom);
        return joueur != null ? joueur : tape.apply(nom);
    }

    @Nullable
    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        // Une liste vide, jamais null : null donnerait la liste des joueurs par défaut de Bukkit
        List<String> completions = new ArrayList<>();
        if (args.length != 1 || !sender.hasPermission("shmails.send")) {
            return completions;
        }
        String partialName = args[0].toLowerCase();
        for (Player onlinePlayer : Bukkit.getOnlinePlayers()) {
            if (!onlinePlayer.equals(sender) && onlinePlayer.getName().toLowerCase().startsWith(partialName)
                && (!(sender instanceof Player viewer) || viewer.canSee(onlinePlayer))) {
                completions.add(onlinePlayer.getName());
            }
        }
        completions.sort(String.CASE_INSENSITIVE_ORDER);
        return completions;
    }
}
