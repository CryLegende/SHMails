package org.Cry_Legende.sHMails.commands;

import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.sHMails.manager.ConfigManager;
import org.Cry_Legende.sHMails.manager.GUIManager;
import org.Cry_Legende.sHMails.manager.MailManager;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.util.StringUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * /shmails (alias shmailadmin, shma) : racine d'administration de SHMails. view, reports, spy, clear et reload ont
 * chacune leur permission shmails.admin.&lt;sous-commande&gt;. Un expéditeur qui n'a aucun droit d'administration
 * obtient exactement le comportement de /mail, comme quand /shmails n'était qu'un alias de /mail.
 */
public class AdminMailCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of("view", "reports", "spy", "clear", "reload");
    private static final String PERMISSION_PREFIX = "shmails.admin.";

    private final SHMails plugin;
    private final ConfigManager configManager;
    private final GUIManager guiManager;
    private final MailManager mailManager;
    private final MailCommand mailCommand;

    public AdminMailCommand(SHMails plugin, MailCommand mailCommand) {
        this.plugin = plugin;
        this.configManager = plugin.getConfigManager();
        this.guiManager = plugin.getGuiManager();
        this.mailManager = plugin.getMailManager();
        this.mailCommand = mailCommand;
    }

    private static boolean can(CommandSender sender, String subCommand) {
        return sender.hasPermission(PERMISSION_PREFIX + subCommand);
    }

    /** Vrai si l'expéditeur a au moins un droit d'administration de SHMails. */
    private static boolean hasAnyAdmin(CommandSender sender) {
        return SUBCOMMANDS.stream().anyMatch(sub -> can(sender, sub)) || sender.hasPermission("shmails.admin.view.interact");
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!hasAnyAdmin(sender)) {
            // Comme avant : /shmails était un alias de /mail
            return mailCommand.onCommand(sender, command, label, args);
        }

        String subCommand = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        if (!SUBCOMMANDS.contains(subCommand) || !can(sender, subCommand)) {
            sendUsage(sender);
            return true;
        }
        Player playerSender = (sender instanceof Player) ? (Player) sender : null;

        switch (subCommand) {
            case "view":
                if (playerSender == null) {
                    configManager.send(sender, "must_be_player");
                    return true;
                }
                if (args.length < 2) {
                    configManager.send(sender, "admin_usage_view");
                    configManager.playSound(playerSender, "action_error");
                    return true;
                }

                OfflinePlayer targetPlayerView = MailCommand.player(args[1]);
                if (!targetPlayerView.hasPlayedBefore() && !targetPlayerView.isOnline()) {
                    configManager.send(sender, "player_not_found", "%player%", args[1]);
                    configManager.playSound(playerSender, "action_error");
                    return true;
                }
                configManager.send(sender, "admin_view_opening", "%player%",
                    targetPlayerView.getName() != null ? targetPlayerView.getName() : configManager.getRawMessage("unknown_name"));
                guiManager.openBox(playerSender, targetPlayerView.getUniqueId(), 1);
                break;

            case "reports":
                if (playerSender == null) {
                    configManager.send(sender, "must_be_player");
                    return true;
                }
                guiManager.openReports(playerSender, 1);
                break;

            case "spy":
                if (playerSender == null) {
                    configManager.send(sender, "must_be_player");
                    return true;
                }

                UUID spyUUID = playerSender.getUniqueId();
                if (plugin.isSpying(spyUUID)) {
                    plugin.removeSpy(spyUUID);
                    configManager.send(playerSender, "admin_spy_off");
                    configManager.playSound(playerSender, "spy_off");
                } else {
                    plugin.addSpy(spyUUID);
                    configManager.send(playerSender, "admin_spy_on");
                    configManager.playSound(playerSender, "spy_on");
                }
                break;

            case "reload":
                if (plugin.reload(sender)) {
                    configManager.send(sender, "admin_config_reloaded");
                    configManager.send(sender, "admin_reload_note");
                    if (playerSender != null) configManager.playSound(playerSender, "reload");
                    plugin.getLogger().info("Configuration rechargée par " + sender.getName() + ".");
                }
                break;

            case "clear":
                if (args.length < 2) {
                    configManager.send(sender, "admin_usage_clear");
                    if (playerSender != null) configManager.playSound(playerSender, "action_error");
                    return true;
                }
                OfflinePlayer playerToClear = MailCommand.player(args[1]);
                if (!playerToClear.hasPlayedBefore() && !playerToClear.isOnline()) {
                    configManager.send(sender, "player_not_found", "%player%", args[1]);
                    if (playerSender != null) configManager.playSound(playerSender, "action_error");
                    return true;
                }

                String playerName = playerToClear.getName() != null ? playerToClear.getName() : args[1];
                mailManager.archiveAll(playerToClear.getUniqueId(), moved -> {
                    configManager.send(sender, "admin_mails_archived", "%player%", playerName,
                        "%mails%", configManager.count("mail", moved));
                    if (playerSender != null) configManager.playSound(playerSender, "mail_archived");
                }, () -> configManager.send(sender, "error_occurred"));
                break;

            default:
                sendUsage(sender);
                break;
        }
        return true;
    }

    /** Une seule ligne d'usage, limitée aux sous-commandes que l'expéditeur peut utiliser. */
    private void sendUsage(CommandSender sender) {
        List<String> allowed = SUBCOMMANDS.stream().filter(sub -> can(sender, sub)).collect(Collectors.toList());
        if (allowed.isEmpty()) {
            configManager.send(sender, "no_permission");
            return;
        }
        configManager.send(sender, "admin_usage", "%subcommands%", String.join("|", allowed));
    }

    @Nullable
    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (!hasAnyAdmin(sender)) {
            return mailCommand.onTabComplete(sender, command, alias, args);
        }

        List<String> completions = new ArrayList<>();
        if (args.length == 1) {
            List<String> subCommands = SUBCOMMANDS.stream().filter(sub -> can(sender, sub)).collect(Collectors.toList());
            StringUtil.copyPartialMatches(args[0], subCommands, completions);
        } else if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if ((sub.equals("view") || sub.equals("clear")) && can(sender, sub)) {
                List<String> playerNames = Bukkit.getOnlinePlayers().stream()
                    .map(Player::getName)
                    .collect(Collectors.toList());
                StringUtil.copyPartialMatches(args[1], playerNames, completions);
            }
        }
        completions.sort(String.CASE_INSENSITIVE_ORDER);
        return completions;
    }
}
