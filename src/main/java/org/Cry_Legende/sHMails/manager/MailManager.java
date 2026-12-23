package org.Cry_Legende.sHMails.manager;

import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.sHMails.api.MailSentEvent;
import org.Cry_Legende.sHMails.model.Draft;
import org.Cry_Legende.sHMails.model.Mail;
import org.Cry_Legende.sHMails.model.Recipient;
import org.Cry_Legende.sHMails.utils.IgnoreLink;
import org.Cry_Legende.sHMails.utils.LiteBansMutes;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.UnaryOperator;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Boîtes aux lettres : envoi, archives, signalement, chargement. Rien n'est supprimé par un joueur ou par le staff : un mail
 * qui quitte la boîte va dans les archives de son destinataire, d'où il s'efface seul après archive_days jours.
 * <p>
 * La mémoire fait foi ({@link MailboxCache}) et n'est modifiée que sur le fil principal ; chaque modification est ensuite
 * écrite par le fil de stockage ({@link StorageThread}), qui fait aussi toutes les lectures, dans l'ordre des demandes.
 * Aucune lecture ni écriture de SQLite ou des fichiers sur le fil principal.
 */
public class MailManager {

    /** Découpe aux espaces, sauf à l'intérieur de guillemets (texte qui en contient). */
    private static final Pattern WORD_SPLIT = Pattern.compile(" (?=([^\"]*\"[^\"]*\")*[^\"]*$)");
    private static final Pattern VARIABLE = Pattern.compile("%([a-z]+)%");
    private static final Pattern COLOR_CODE = Pattern.compile("&(?=[0-9a-fA-FkKlLmMnNoOrRxX#])");
    /** Droit de /shmails spy, vérifié aussi à chaque ligne d'espionnage. */
    public static final String SPY_PERMISSION = "shmails.admin.spy";
    /** Envoie autant de mails qu'il veut (send_cooldown_seconds, max_sends_per_hour). */
    private static final String NO_LIMIT_PERMISSION = "shmails.bypass.limit";
    private static final long HOUR = 3_600_000L;
    private static final long DAY = 24 * HOUR;

    private final SHMails plugin;
    private final ConfigManager configManager;
    private final MailStore store;
    private final StorageThread storage;
    private final MailboxCache cache = new MailboxCache();
    private final LiteBansMutes mutes;
    private final IgnoreLink ignored;
    private final SendLimiter sends = new SendLimiter();
    private final SendLimiter reports = new SendLimiter();
    /** Mails signalés que le staff n'a pas encore lus. */
    private volatile int openReports;
    // Motif de date_format, relu au reload
    private volatile String datePattern;
    // Format de date gardé d'un menu à l'autre (le créer coûtait un dixième du menu) ; pas partageable entre fils : sous verrou
    private SimpleDateFormat dateFormat;
    private String dateFormatPattern;

    public MailManager(SHMails plugin) {
        this.plugin = plugin;
        this.configManager = plugin.getConfigManager();
        DatabaseManager database = plugin.getDatabaseManager();
        this.store = database != null ? database : new YamlStore(plugin.getDataFolder(), plugin.getLogger());
        this.storage = new StorageThread("SHMails-stockage", plugin.getLogger());
        this.datePattern = configManager.getDateFormat();
        this.mutes = new LiteBansMutes(plugin.getLogger(), Bukkit.getPluginManager().isPluginEnabled("LiteBans"));
        this.ignored = new IgnoreLink(plugin.getLogger(), Bukkit.getPluginManager().isPluginEnabled("SHIgnore"));
        refreshOpenReports();
    }

    /** Relit date_format de config.yml (rechargement). */
    public void reloadDateFormat() {
        this.datePattern = configManager.getDateFormat();
    }

    /** Arrêt du plugin : termine les lectures et écritures déjà demandées. */
    public void stop() {
        if (!storage.stop(10)) {
            plugin.getLogger().warning("Des écritures de mails n'ont pas pu être terminées à l'arrêt.");
        }
    }

    // ------------------------------------------------------------------ lecture

    /** Mails de la boîte, du plus récent au plus ancien ; vide tant qu'elle n'est pas chargée (voir {@link #load}). */
    public List<Mail> getBox(UUID owner) {
        List<Mail> box = new ArrayList<>();
        for (Mail mail : cache.get(owner)) {
            if (!mail.isArchived()) box.add(mail);
        }
        return box;
    }

    /** Mails archivés, du dernier rangé au plus ancien ; vide tant que la boîte n'est pas chargée. */
    public List<Mail> getArchives(UUID owner) {
        List<Mail> archives = new ArrayList<>();
        for (Mail mail : cache.get(owner)) {
            if (mail.isArchived()) archives.add(mail);
        }
        archives.sort(Comparator.comparingLong(Mail::getArchivedAt).reversed());
        return archives;
    }

    /** Mails de la boîte auxquels le joueur n'a pas répondu. */
    public int countUnanswered(UUID owner) {
        int count = 0;
        for (Mail mail : cache.get(owner)) {
            if (!mail.isArchived() && mail.getRepliedAt() == 0) count++;
        }
        return count;
    }

    /** Mail de la boîte ou des archives d'un joueur, null s'il n'y est plus. */
    public Mail getMail(UUID owner, UUID mailId) {
        for (Mail mail : cache.get(owner)) {
            if (mail.getMailId().equals(mailId)) {
                return mail;
            }
        }
        return null;
    }

    /** Mails signalés que le staff n'a pas encore lus. */
    public int getOpenReports() {
        return openReports;
    }

    // ------------------------------------------------------------------ envoi

    /** Un envoi en cours : ses destinataires sont traités un par un, puis son auteur reçoit un seul compte rendu. */
    private static final class Sending {
        private final Player author;
        private final Draft draft;
        private final Runnable onDelivered;
        private final List<String> delivered = new ArrayList<>();
        private final List<String> missed = new ArrayList<>();
        private long reservedAt;
        private int left;
        /** Mails de la dernière boîte trouvée pleine, 0 si aucune ne l'était. */
        private int fullBox;

        private Sending(Player author, Draft draft, Runnable onDelivered) {
            this.author = author;
            this.draft = draft;
            this.onDelivered = onDelivered;
        }
    }

    /**
     * Envoie un mail à un joueur, ou le même à plusieurs (toute une île) : un seul envoi pour l'anti-abus. La commande, les
     * fenêtres et le chat passent tous par ici. Rien ne part si l'auteur est muet (LiteBans), s'il écrit trop vite, ou si
     * lui et le destinataire s'ignorent (SHIgnore) ; il lit toujours pourquoi.
     *
     * @param onDelivered lancé sur le fil principal quand le mail est remis à au moins un joueur (peut être null)
     */
    public void send(Player author, List<Recipient> recipients, Draft draft, Runnable onDelivered) {
        plugin.onMain(() -> {
            UUID authorId = author.getUniqueId();
            Sending sending = new Sending(author, draft, onDelivered);
            List<Recipient> reachable = new ArrayList<>();
            for (Recipient recipient : recipients) {
                if (draft.kind() == Draft.Kind.ISLAND) {
                    if (ignored.check(author, recipient.uuid()) == IgnoreLink.Block.NONE) reachable.add(recipient);
                    else sending.missed.add(recipient.name());
                } else {
                    if (isRefused(author, recipient)) return;
                    reachable.add(recipient);
                }
            }
            if (!author.hasPermission(NO_LIMIT_PERMISSION)) {
                sending.reservedAt = System.currentTimeMillis();
                long wait = sends.acquire(authorId, sending.reservedAt, configManager.getSendCooldownSeconds() * 1000L,
                    configManager.getMaxSendsPerHour(), HOUR);
                if (wait > 0) {
                    refuse(author, "send_too_fast", "%time%", configManager.duration(wait));
                    return;
                }
            }
            if (!mutes.active() || !configManager.isMutedSendersBlocked()) {
                post(sending, reachable);
                return;
            }
            InetSocketAddress address = author.getAddress();
            String ip = address == null || address.getAddress() == null ? null : address.getAddress().getHostAddress();
            storage.submit(() -> {
                boolean muted = mutes.isMuted(authorId, ip);
                plugin.onMain(() -> {
                    if (muted) {
                        sends.release(authorId, sending.reservedAt);
                        refuse(author, "sender_muted");
                    } else {
                        post(sending, reachable);
                    }
                });
            });
        });
    }

    /** Temps que ce joueur doit encore attendre avant d'envoyer un mail, en millisecondes ; 0 s'il peut écrire. */
    public long sendWait(Player author) {
        return author.hasPermission(NO_LIMIT_PERMISSION) ? 0 : sends.timeLeft(author.getUniqueId(), System.currentTimeMillis(),
            configManager.getSendCooldownSeconds() * 1000L, configManager.getMaxSendsPerHour(), HOUR);
    }

    /** L'auteur et ce joueur s'ignorent-ils (/ignore) ? Si oui, l'auteur est prévenu : aucun mail ne partira. */
    public boolean isRefused(Player author, Recipient recipient) {
        IgnoreLink.Block block = ignored.check(author, recipient.uuid());
        if (block == IgnoreLink.Block.NONE) return false;
        refuse(author, block == IgnoreLink.Block.BY_RECIPIENT ? "recipient_ignores_you" : "you_ignore_recipient",
            "%recipient%", recipient.name());
        return true;
    }

    private void refuse(Player player, String message, String... replacements) {
        configManager.send(player, message, replacements);
        configManager.playSound(player, "action_error");
    }

    /** Charge la boîte de chaque destinataire (par le fil de stockage si elle n'est pas en mémoire), puis y met le mail. */
    private void post(Sending sending, List<Recipient> recipients) {
        sending.left = recipients.size();
        if (recipients.isEmpty()) {
            finish(sending);
            return;
        }
        for (Recipient recipient : recipients) {
            loadThenDeliver(sending, recipient);
        }
    }

    private void loadThenDeliver(Sending sending, Recipient recipient) {
        load(recipient.uuid(), () -> deliver(sending, recipient), () -> {
            sending.missed.add(recipient.name());
            treated(sending);
        });
    }

    /** Fil principal, boîte du destinataire en mémoire. */
    private void deliver(Sending sending, Recipient recipient) {
        UUID owner = recipient.uuid();
        List<Mail> mails = cache.box(owner);
        if (mails == null) {
            // le destinataire vient de partir (fil de monde) et sa boîte avec lui : relue
            loadThenDeliver(sending, recipient);
            return;
        }
        int max = configManager.getMaxMailsPerPlayer();
        int size = getBox(owner).size();
        if (max > 0 && size >= max && !makeRoom(owner, mails)) {
            sending.fullBox = size;
            sending.missed.add(recipient.name());
        } else {
            Player author = sending.author;
            Draft draft = sending.draft;
            Mail mail = new Mail(author.getUniqueId(), author.getName(), owner, draft.subject(), draft.text(),
                draft.kind() == Draft.Kind.ISLAND);
            mails.add(0, mail);
            cache.changed(owner);
            write("Mail de " + author.getName() + " pour " + owner + " non enregistré", () -> store.insert(mail));
            sending.delivered.add(recipient.name());
            Player online = Bukkit.getPlayer(owner);
            if (online != null && online.isOnline()) {
                configManager.send(online, "mail_received_notification", "%sender%", author.getName());
                configManager.playSound(online, "mail_received");
            }
        }
        releaseIfUnused(owner);
        treated(sending);
    }

    /**
     * Boîte pleine : le plus ancien mail déjà répondu part dans les archives. Faux s'il n'y en a pas : un mail auquel le
     * joueur n'a pas répondu ne quitte jamais sa boîte tout seul.
     */
    private boolean makeRoom(UUID owner, List<Mail> mails) {
        Mail oldest = null;
        for (Mail mail : mails) {
            if (!mail.isArchived() && mail.getRepliedAt() > 0
                && (oldest == null || mail.getTimestamp() < oldest.getTimestamp())) {
                oldest = mail;
            }
        }
        if (oldest == null) return false;
        replace(owner, mails, List.of(oldest.archived(System.currentTimeMillis())));
        return true;
    }

    private void treated(Sending sending) {
        if (--sending.left == 0) finish(sending);
    }

    private void finish(Sending sending) {
        Player author = sending.author;
        Draft draft = sending.draft;
        if (sending.delivered.isEmpty()) {
            sends.release(author.getUniqueId(), sending.reservedAt);
        } else {
            if (sending.onDelivered != null) sending.onDelivered.run();
            String names = String.join(", ", sending.delivered);
            // Lancé même si l'auteur vient de partir : la modération lit tout ce qui a été remis
            new MailSentEvent(author, names, draft.full()).callEvent();
            tellSpies(plugin.getMailSpies(), Bukkit::getPlayer, spyLine(configManager, author.getName(), names, draft.full()));
        }
        if (!author.isOnline()) return;
        if (!sending.delivered.isEmpty()) {
            switch (draft.kind()) {
                case ISLAND -> configManager.send(author, "island_mail_sent", "%members%",
                    configManager.count("member", sending.delivered.size()));
                case REPLY -> configManager.send(author, "reply_message_sent", "%recipient%", sending.delivered.getFirst());
                case MAIL -> configManager.send(author, "mail_sent", "%recipient%", sending.delivered.getFirst());
            }
            configManager.playSound(author, "mail_sent");
        }
        if (sending.missed.isEmpty()) return;
        if (draft.kind() == Draft.Kind.ISLAND) {
            configManager.send(author, "island_mail_missed", "%names%", String.join(", ", sending.missed));
        } else if (sending.fullBox > 0) {
            configManager.send(author, "recipient_mailbox_full", "%recipient%", sending.missed.getFirst(),
                "%current%", String.valueOf(sending.fullBox), "%max%", String.valueOf(configManager.getMaxMailsPerPlayer()));
        } else {
            configManager.send(author, "error_occurred");
        }
        if (sending.delivered.isEmpty()) configManager.playSound(author, "action_error");
    }

    /**
     * Envoie la ligne d'espionnage aux admins qui espionnent, s'ils sont en ligne et ont encore shmails.admin.spy :
     * l'espionnage reste allumé d'une connexion à l'autre, un admin qui a perdu ce droit ne lit plus les mails.
     */
    public static void tellSpies(Iterable<UUID> spies, Function<UUID, Player> players, String line) {
        for (UUID spyUUID : spies) {
            Player spy = players.apply(spyUUID);
            if (spy != null && spy.isOnline() && spy.hasPermission(SPY_PERMISSION)) {
                spy.sendMessage(line);
            }
        }
    }

    /**
     * Ligne d'espionnage d'un mail. Le texte du mail est celui d'un joueur : inséré après les couleurs du format, il
     * s'affiche tel qu'il a été tapé.
     */
    public static String spyLine(ConfigManager config, String sender, String recipient, String message) {
        return config.getRawMessage("admin_spy_format", "%sender%", sender, "%recipient%", recipient)
            .replace("%message%", message);
    }

    // ------------------------------------------------------------------ état d'un mail

    /** Marque un mail comme répondu : il reste dans la boîte. */
    public void markReplied(UUID owner, UUID mailId) {
        change(owner, mailId, mail -> mail.replied(System.currentTimeMillis()), null);
    }

    /** Range un mail dans les archives de son destinataire. */
    public void archive(UUID owner, UUID mailId) {
        change(owner, mailId, mail -> mail.isArchived() ? mail : mail.archived(System.currentTimeMillis()), null);
    }

    /**
     * Range toute la boîte dans les archives.
     *
     * @param onDone reçoit le nombre de mails rangés, sur le fil principal
     */
    public void archiveAll(UUID owner, IntConsumer onDone, Runnable onFailed) {
        load(owner, () -> {
            List<Mail> mails = cache.box(owner);
            List<Mail> moved = new ArrayList<>();
            long now = System.currentTimeMillis();
            for (Mail mail : getBox(owner)) {
                moved.add(mail.archived(now));
            }
            if (mails != null && !moved.isEmpty()) replace(owner, mails, moved);
            releaseIfUnused(owner);
            onDone.accept(moved.size());
        }, onFailed);
    }

    /**
     * Remet un mail archivé dans la boîte.
     *
     * @param onDone reçoit faux si la boîte est pleine : le mail est resté dans les archives
     */
    public void restore(UUID owner, UUID mailId, Consumer<Boolean> onDone) {
        load(owner, () -> {
            int max = configManager.getMaxMailsPerPlayer();
            boolean room = max <= 0 || getBox(owner).size() < max;
            if (room) change(owner, mailId, mail -> mail.isArchived() ? mail.restored() : mail, null);
            onDone.accept(room);
        }, null);
    }

    /** Change l'état d'un mail, sa boîte étant chargée d'abord si elle n'est plus en mémoire (son propriétaire est parti). */
    private void change(UUID owner, UUID mailId, UnaryOperator<Mail> change, Runnable onDone) {
        load(owner, () -> {
            List<Mail> mails = cache.box(owner);
            Mail mail = getMail(owner, mailId);
            Mail changed = mail == null ? null : change.apply(mail);
            if (mails != null && changed != mail) replace(owner, mails, List.of(changed));
            releaseIfUnused(owner);
            if (onDone != null) onDone.run();
        }, null);
    }

    /** Remplace des mails d'une boîte en mémoire par leur nouvel état, puis l'écrit. */
    private void replace(UUID owner, List<Mail> mails, List<Mail> changed) {
        for (Mail mail : changed) {
            int index = mails.indexOf(mail); // même identifiant
            if (index >= 0) mails.set(index, mail);
        }
        cache.changed(owner);
        write("État de " + changed.size() + " mail(s) de " + owner + " non enregistré", () -> store.update(changed));
    }

    // ------------------------------------------------------------------ signalement

    /** Signale au staff un mail reçu par ce joueur, une seule fois par mail. */
    public void report(Player reporter, UUID mailId) {
        UUID owner = reporter.getUniqueId();
        load(owner, () -> {
            List<Mail> mails = cache.box(owner);
            Mail mail = getMail(owner, mailId);
            if (mails == null || mail == null) {
                refuse(reporter, "error_mail_not_found");
                return;
            }
            if (mail.getReportedAt() > 0) {
                refuse(reporter, "report_already");
                return;
            }
            long now = System.currentTimeMillis();
            long wait = reports.acquire(owner, now, configManager.getReportCooldownSeconds() * 1000L, 0, 0);
            if (wait > 0) {
                refuse(reporter, "report_too_fast", "%time%", configManager.duration(wait));
                return;
            }
            Mail reported = mail.reported(now);
            replace(owner, mails, List.of(reported));
            refreshOpenReports();
            configManager.send(reporter, "report_sent", "%sender%", mail.getSenderName());
            configManager.playSound(reporter, "report_sent");
            runReportCommands(reporter, reported);
        }, () -> refuse(reporter, "error_occurred"));
    }

    /** Le staff a lu ce signalement : il quitte la liste, et son archive peut s'effacer comme les autres. */
    public void closeReport(Mail mail, Runnable onDone) {
        change(mail.getRecipientUUID(), mail.getMailId(),
            current -> current.isReportOpen() ? current.reportClosed(System.currentTimeMillis()) : current, () -> {
                refreshOpenReports();
                onDone.run();
            });
    }

    /** Un mail signalé et le pseudo de celui qui l'a reçu et signalé (null s'il est inconnu). */
    public record Report(Mail mail, String recipientName) {
    }

    /** Lit les mails signalés que le staff n'a pas encore lus, puis les donne sur le fil principal. */
    public void loadOpenReports(Consumer<List<Report>> onLoaded, Runnable onFailed) {
        storage.submit(() -> {
            try {
                List<Report> open = new ArrayList<>();
                for (Mail mail : store.openReports()) {
                    // le pseudo d'un joueur absent se lit dans son fichier : ici, jamais sur le fil principal
                    open.add(new Report(mail, Bukkit.getOfflinePlayer(mail.getRecipientUUID()).getName()));
                }
                openReports = open.size();
                plugin.onMain(() -> onLoaded.accept(open));
            } catch (SQLException | IOException e) {
                plugin.getLogger().severe("Mails signalés illisibles : " + e.getMessage());
                plugin.onMain(onFailed);
            }
        });
    }

    private void refreshOpenReports() {
        storage.submit(() -> {
            try {
                openReports = store.openReports().size();
            } catch (SQLException | IOException e) {
                plugin.getLogger().severe("Mails signalés illisibles : " + e.getMessage());
            }
        });
    }

    /** Lance les commandes de signalement.commandes, avec tout ce qu'il faut savoir du mail. */
    private void runReportCommands(Player reporter, Mail mail) {
        Map<String, String> values = Map.of(
            "signaleur", reporter.getName(),
            "auteur", mail.getSenderName(),
            "date", formatDate(mail.getTimestamp()),
            "message", plain(new Draft(mail.getSubject(), mail.getMessage(), Draft.Kind.MAIL).full()));
        for (String line : configManager.getReportCommands()) {
            boolean asPlayer = line.startsWith("[joueur]");
            String command = fill(line.replaceFirst("^\\[(joueur|console)]\\s*", ""), values);
            try {
                boolean known = asPlayer ? reporter.performCommand(command) : Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
                if (!known) plugin.getLogger().warning("signalement.commandes : commande inconnue « " + line + " »");
            } catch (RuntimeException e) {
                plugin.getLogger().log(Level.WARNING, "signalement.commandes : « " + line + " » en échec", e);
            }
        }
    }

    /** Remplace les %variables% en une seule fois : ce qu'un joueur a écrit n'est jamais relu comme une variable. */
    static String fill(String template, Map<String, String> values) {
        return VARIABLE.matcher(template).replaceAll(match ->
            Matcher.quoteReplacement(values.getOrDefault(match.group(1), match.group())));
    }

    /** Texte d'un joueur pour une commande qui lit les couleurs : ses « &amp;c » s'affichent tels qu'ils ont été tapés. */
    static String plain(String text) {
        return COLOR_CODE.matcher(text).replaceAll("&\u200c"); // caractère de largeur nulle entre le & et la lettre
    }

    // ------------------------------------------------------------------ archives

    /** Archivés avant cette date : à effacer. */
    private long expiredBefore() {
        return System.currentTimeMillis() - configManager.getArchiveDays() * DAY;
    }

    /** Jours restants avant l'effacement d'un mail archivé, 1 au moins. */
    public int daysLeft(Mail mail) {
        return daysLeft(mail.getArchivedAt(), configManager.getArchiveDays(), System.currentTimeMillis());
    }

    static int daysLeft(long archivedAt, int days, long now) {
        long left = archivedAt + days * DAY - now;
        return (int) Math.max(1, (left + DAY - 1) / DAY);
    }

    /** Efface les mails restés assez longtemps dans les archives (tâche de fond). */
    public void purgeArchives() {
        plugin.onMain(() -> {
            long before = expiredBefore();
            for (UUID owner : cache.owners()) {
                List<Mail> mails = cache.box(owner);
                if (mails != null && mails.removeIf(mail -> mail.isExpired(before))) cache.changed(owner);
            }
            sends.forget(System.currentTimeMillis() - HOUR);
            reports.forget(System.currentTimeMillis() - HOUR);
            storage.submit(() -> {
                try {
                    int erased = store.purge(before);
                    if (erased > 0) {
                        plugin.getLogger().info(erased + " mail(s) archivé(s) depuis plus de " + configManager.getArchiveDays() + " jours effacé(s).");
                    }
                } catch (SQLException | IOException e) {
                    plugin.getLogger().severe("Archives trop anciennes non effacées : " + e.getMessage());
                }
            });
        });
    }

    // ------------------------------------------------------------------ textes

    public synchronized String formatDate(long timestamp) {
        try {
            String pattern = datePattern;
            if (dateFormat == null || !pattern.equals(dateFormatPattern)) {
                dateFormat = new SimpleDateFormat(pattern);
                dateFormatPattern = pattern;
            }
            return dateFormat.format(new Date(timestamp));
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to format date: " + timestamp + " with format " + configManager.getDateFormat());
            return "Date Error";
        }
    }

    /** Coupe le texte d'un mail en lignes d'au plus {@code maxLength} caractères (description de l'item). */
    static List<String> wrap(String message, int maxLength) {
        List<String> loreLines = new ArrayList<>();
        StringBuilder currentLine = new StringBuilder();
        // Sans guillemet, le motif coupe à chaque espace : découpe directe, sans parcourir la fin du texte à chaque espace
        String[] words = message.indexOf('"') < 0 ? message.split(" ") : WORD_SPLIT.split(message);
        for (String word : words) {
            if (currentLine.length() + word.length() + (currentLine.length() > 0 ? 1 : 0) > maxLength) {
                if (currentLine.length() > 0) loreLines.add(currentLine.toString());
                currentLine = new StringBuilder(word);
                while (currentLine.length() > maxLength) {
                    loreLines.add(currentLine.substring(0, maxLength));
                    currentLine = new StringBuilder(currentLine.substring(maxLength));
                }
            } else {
                if (currentLine.length() > 0) {
                    currentLine.append(" ");
                }
                currentLine.append(word);
            }
        }
        if (currentLine.length() > 0) {
            loreLines.add(currentLine.toString());
        }
        return loreLines;
    }

    // ------------------------------------------------------------------ mémoire et stockage

    /**
     * Met la boîte en mémoire (lue par le fil de stockage si elle n'y est pas), puis lance le rappel sur le fil principal.
     * La mémoire fait foi : une boîte déjà chargée n'est jamais relue par-dessus.
     *
     * @param onFailed lancé sur le fil principal si la boîte ne peut pas être lue (peut être null)
     */
    public void load(UUID owner, Runnable onLoaded, Runnable onFailed) {
        if (cache.contains(owner)) {
            plugin.onMain(onLoaded);
            return;
        }
        int version = cache.version(owner);
        storage.submit(() -> {
            List<Mail> loaded;
            try {
                loaded = store.load(owner);
                loaded.removeIf(mail -> mail.isExpired(expiredBefore()));
            } catch (SQLException | IOException | RuntimeException e) {
                plugin.getLogger().log(Level.SEVERE, "Boîte de " + owner + " illisible : " + e.getMessage());
                if (onFailed != null) plugin.onMain(onFailed);
                return;
            }
            plugin.onMain(() -> {
                if (cache.install(owner, loaded, version) == null) {
                    // écrite pendant la lecture : relue après cette écriture
                    load(owner, onLoaded, onFailed);
                    return;
                }
                onLoaded.run();
                releaseIfUnused(owner);
            });
        });
    }

    /**
     * Retire de la mémoire la boîte d'un joueur hors ligne que plus aucun admin ne consulte (destinataire d'un mail,
     * boîte vue par /shmails view). Toute modification est déjà partie au stockage : rien à sauvegarder.
     */
    public void releaseIfUnused(UUID owner) {
        if (Bukkit.getPlayer(owner) == null) unload(owner);
    }

    /** Départ du joueur : sa boîte quitte la mémoire, sauf si un admin la consulte. Peut être appelé d'un fil de monde. */
    public void unload(UUID owner) {
        GUIManager guiManager = plugin.getGuiManager();
        if (guiManager != null && guiManager.isViewedByAdmin(owner)) return;
        cache.remove(owner);
    }

    private interface Write {
        void run() throws SQLException, IOException;
    }

    /** Écriture confiée au fil de stockage ; une erreur est notée dans la console avec ce qui a été perdu. */
    private void write(String failure, Write operation) {
        storage.submit(() -> {
            try {
                operation.run();
            } catch (SQLException | IOException e) {
                plugin.getLogger().severe(failure + " : " + e.getMessage());
            }
        });
    }
}
