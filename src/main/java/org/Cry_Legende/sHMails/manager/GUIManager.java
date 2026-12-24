package org.Cry_Legende.sHMails.manager;

import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.sHMails.model.Mail;
import org.Cry_Legende.sHMails.model.Recipient;
import org.Cry_Legende.sHMails.utils.Heads;
import org.Cry_Legende.sHMails.utils.Island;
import org.Cry_Legende.sHMails.utils.ItemBuilder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntConsumer;

/**
 * Menus du plugin : la boîte, ses archives, le choix d'un joueur à qui écrire et, pour le staff, les mails signalés. Tout
 * se passe sur le fil principal.
 */
public class GUIManager {

    /** Droit d'agir (répondre, archiver, remettre) dans la boîte d'un autre joueur ouverte par /shmails view. */
    private static final String INTERACT_PERMISSION = "shmails.admin.view.interact";
    /** Droit de lire les mails signalés (/shmails reports). */
    public static final String REPORTS_PERMISSION = "shmails.admin.reports";

    private final SHMails plugin;
    private final ConfigManager configManager;
    private final MailManager mailManager;

    /** Boîte d'un autre joueur ouverte par un admin. Concurrente : un départ peut la vider depuis un fil de monde. */
    private final Map<UUID, UUID> viewingMailboxOwner = new ConcurrentHashMap<>();

    /** Un joueur proposé dans le menu « Écrire ». */
    record Contact(Recipient recipient, boolean member, boolean online) {
    }

    public GUIManager(SHMails plugin) {
        this.plugin = plugin;
        this.configManager = plugin.getConfigManager();
        this.mailManager = plugin.getMailManager();
    }

    // ------------------------------------------------------------------ boîte et archives

    /** Ouvre une boîte aux lettres : la sienne, ou celle d'un autre joueur pour le staff. */
    public void openBox(Player viewer, UUID owner, int page) {
        withMails(viewer, owner, () -> showBox(viewer, owner, page));
    }

    public void openArchives(Player viewer, UUID owner, int page) {
        withMails(viewer, owner, () -> showArchives(viewer, owner, page));
    }

    /** Charge la boîte si elle n'est pas en mémoire (hors du fil principal), puis l'affiche. */
    private void withMails(Player viewer, UUID owner, Runnable show) {
        mailManager.load(owner, () -> {
            // Parti pendant la lecture de la boîte : rien à afficher ni à retenir pour lui
            if (!SHMails.isHere(viewer)) return;
            UUID previous = viewer.getUniqueId().equals(owner)
                ? viewingMailboxOwner.remove(viewer.getUniqueId())
                : viewingMailboxOwner.put(viewer.getUniqueId(), owner);
            if (previous != null && !previous.equals(owner)) {
                mailManager.releaseIfUnused(previous);
            }
            show.run();
        }, () -> fail(viewer, "error_occurred"));
    }

    private void showBox(Player viewer, UUID owner, int askedPage) {
        boolean own = viewer.getUniqueId().equals(owner);
        List<Mail> mails = mailManager.getBox(owner);
        List<Integer> slots = configManager.getSlots("gui.mail_slots");
        int pages = pages(mails.size(), slots.size());
        int page = clamp(askedPage, pages);
        String title = own ? configManager.getRawMessage("gui.title", page(page, pages))
            : configManager.getRawMessage("admin_mails_view_title_prefix") + name(owner)
                + configManager.getRawMessage("admin_mails_view_title_pages", page(page, pages));

        MailMenu menu = menu(title);
        fillPage(slots, mails, page, (slot, mail) -> menu.set(slot, mailItem(mail, "gui.mail_item.lore", null,
                own && canReport(mail) ? "gui.mail_item.report_line" : null),
            (player, click) -> clickMail(player, owner, mail, menu, slot, page, click)));
        if (mails.isEmpty()) {
            button(menu, "gui.empty_item", null);
        }

        button(menu, "gui.close_item", (player, click) -> {
            player.closeInventory();
            configManager.playSound(player, "gui_close");
        });
        arrows(menu, page, pages, target -> openBox(viewer, owner, target));
        if (own && viewer.hasPermission("shmails.send")) {
            button(menu, "gui.write_item", (player, click) -> {
                configManager.playSound(player, "gui_page");
                openWrite(player, 1);
            });
        }
        if (own && !mails.isEmpty()) {
            button(menu, "gui.archive_all_item", (player, click) -> archiveAll(player),
                "%days%", String.valueOf(configManager.getArchiveDays()));
        }
        button(menu, "gui.archives_item", (player, click) -> {
                configManager.playSound(player, "gui_page");
                openArchives(player, owner, 1);
            }, "%mails%", configManager.count("mail", mailManager.getArchives(owner).size()),
            "%days%", String.valueOf(configManager.getArchiveDays()));
        button(menu, "gui.info_button_item", null);
        show(viewer, menu, slots);
    }

    private void clickMail(Player player, UUID owner, Mail shown, MailMenu menu, int slot, int page, ClickType click) {
        Mail mail = current(player, owner, shown);
        if (mail == null || mail.isArchived()) {
            openBox(player, owner, page);
            return;
        }
        if (!mayAct(player, owner)) return;
        if (click == ClickType.LEFT) {
            plugin.getMailDialogs().openMail(player, owner, mail);
        } else if (click == ClickType.RIGHT) {
            menu.clear(slot);
            archive(player, owner, mail);
            openBox(player, owner, page);
        } else {
            shiftClick(player, owner, mail, click);
        }
    }

    /** Shift + clic : signaler, dans la boîte comme dans les archives, mais jamais dans celles d'un autre. */
    private void shiftClick(Player player, UUID owner, Mail mail, ClickType click) {
        if (click.isShiftClick() && player.getUniqueId().equals(owner) && canReport(mail)) {
            plugin.getMailDialogs().confirmReport(player, mail);
        }
    }

    /** Range un mail dans les archives et le dit. */
    public void archive(Player player, UUID owner, Mail mail) {
        mailManager.archive(owner, mail.getMailId());
        configManager.send(player, "mail_archived", "%days%", configManager.count("day", configManager.getArchiveDays()));
        configManager.playSound(player, "mail_archived");
    }

    private void archiveAll(Player player) {
        UUID owner = player.getUniqueId();
        mailManager.archiveAll(owner, moved -> {
            if (moved > 0) {
                configManager.send(player, "mails_archived", "%mails%", configManager.count("mail", moved),
                    "%days%", configManager.count("day", configManager.getArchiveDays()));
                configManager.playSound(player, "mail_archived");
            }
            openBox(player, owner, 1);
        }, () -> fail(player, "error_occurred"));
    }

    private void showArchives(Player viewer, UUID owner, int askedPage) {
        boolean own = viewer.getUniqueId().equals(owner);
        List<Mail> mails = mailManager.getArchives(owner);
        List<Integer> slots = configManager.getSlots("gui.mail_slots");
        int pages = pages(mails.size(), slots.size());
        int page = clamp(askedPage, pages);
        String title = configManager.getRawMessage("gui.archives.title", page(page, pages));

        MailMenu menu = menu(own ? title : configManager.getRawMessage("admin_mails_view_title_prefix") + name(owner)
            + configManager.getRawMessage("admin_archives_view_title_pages", page(page, pages)));
        fillPage(slots, mails, page, (slot, mail) -> menu.set(slot, mailItem(mail, "gui.archives.lore", null,
                own && canReport(mail) ? "gui.mail_item.report_line" : null),
            (player, click) -> clickArchived(player, owner, mail, menu, slot, page, click)));
        if (mails.isEmpty()) {
            button(menu, "gui.archives.empty_item", null);
        }
        back(menu, () -> openBox(viewer, owner, 1));
        arrows(menu, page, pages, target -> openArchives(viewer, owner, target));
        show(viewer, menu, slots);
    }

    private void clickArchived(Player player, UUID owner, Mail shown, MailMenu menu, int slot, int page, ClickType click) {
        Mail mail = current(player, owner, shown);
        if (mail == null || !mail.isArchived()) {
            openArchives(player, owner, page);
            return;
        }
        if (!mayAct(player, owner)) return;
        if (click == ClickType.LEFT) {
            plugin.getMailDialogs().openArchived(player, owner, mail, page);
        } else if (click == ClickType.RIGHT) {
            menu.clear(slot);
            restore(player, owner, mail, page);
        } else {
            shiftClick(player, owner, mail, click);
        }
    }

    /** Remet un mail archivé dans la boîte, le dit, et revient aux archives. */
    public void restore(Player player, UUID owner, Mail mail, int page) {
        mailManager.restore(owner, mail.getMailId(), restored -> {
            if (restored) {
                configManager.send(player, "mail_restored");
                configManager.playSound(player, "mail_restored");
            } else {
                fail(player, "mailbox_full_self");
            }
            openArchives(player, owner, page);
        });
    }

    /** Le mail tel qu'il est maintenant, ou null (et le joueur est prévenu) s'il n'existe plus. */
    private Mail current(Player player, UUID owner, Mail shown) {
        Mail mail = mailManager.getMail(owner, shown.getMailId());
        if (mail == null) fail(player, "error_mail_not_found");
        return mail;
    }

    private boolean mayAct(Player player, UUID owner) {
        if (player.getUniqueId().equals(owner) || player.hasPermission(INTERACT_PERMISSION)) return true;
        fail(player, "error_cannot_interact_adminview");
        return false;
    }

    /** Un mail se signale une fois, s'il vient d'un autre joueur. */
    public boolean canReport(Mail mail) {
        return configManager.isReportEnabled() && mail.getReportedAt() == 0 && mail.isFromPlayer()
            && !mail.getSenderUUID().equals(mail.getRecipientUUID());
    }

    /**
     * Item d'un mail : tête de son auteur, date, objet, texte, ce qu'il est devenu et ce que font les clics.
     *
     * @param recipient pseudo de celui qui l'a reçu et signalé (page du staff), null dans la boîte du joueur
     * @param extraLine ligne de config.yml ajoutée à la fin de la description, ou null
     */
    private ItemStack mailItem(Mail mail, String lorePath, String recipient, String extraLine) {
        List<String> lore = new ArrayList<>();
        for (String line : configManager.getFormattedLore(lorePath, "%date%", mailManager.formatDate(mail.getTimestamp()),
            "%recipient%", recipient, "%reported%", mailManager.formatDate(mail.getReportedAt()))) {
            if (line.contains("%message%")) {
                // la ligne %message% est remplacée par l'objet, toutes les lignes du texte et, pour le joueur, l'état du mail
                addText(lore, mail);
                if (recipient == null) addState(lore, mail);
            } else if (line.contains("%expiry%")) {
                lore.add(expiry(mail));
            } else {
                lore.add(line);
            }
        }
        if (extraLine != null) {
            lore.add(configManager.getRawMessage(extraLine));
        }
        String sender = mail.getSenderName();
        ItemStack icon = mail.isFromPlayer() ? Heads.of(mail.getSenderUUID(), sender)
            : new ItemStack(configManager.getMaterial("gui.mail_item.material"));
        return new ItemBuilder(icon).setName(configManager.getRawMessage("gui.mail_item.name", "%sender%", sender)).setLore(lore).build();
    }

    /** Le texte est celui d'un joueur : inséré après les couleurs de la ligne, il s'affiche tel qu'il a été tapé. */
    private void addText(List<String> lore, Mail mail) {
        if (!mail.getSubject().isEmpty()) {
            lore.add(configManager.getRawMessage("gui.mail_item.subject_line").replace("%subject%", mail.getSubject()));
        }
        if (mail.getMessage() == null || mail.getMessage().isEmpty()) {
            lore.add(configManager.getRawMessage("empty_message"));
        } else {
            String line = configManager.getRawMessage("gui.mail_item.message_line");
            for (String text : MailManager.wrap(mail.getMessage(), configManager.getMaxMessageLineLength())) {
                lore.add(line.replace("%line%", text));
            }
        }
    }

    /** Ce que le mail est devenu, sous son texte : seulement les lignes qui ont quelque chose à dire. */
    private void addState(List<String> lore, Mail mail) {
        List<String> state = new ArrayList<>();
        if (mail.isIsland()) state.add(configManager.getRawMessage("gui.mail_item.island_line"));
        if (mail.getRepliedAt() > 0) {
            state.add(configManager.getRawMessage("gui.mail_item.replied_line", "%date%", mailManager.formatDate(mail.getRepliedAt())));
        }
        if (mail.getReportedAt() > 0) state.add(configManager.getRawMessage("gui.mail_item.reported_line"));
        if (!state.isEmpty()) {
            lore.add("");
            lore.addAll(state);
        }
    }

    private String expiry(Mail mail) {
        return mail.isReportOpen() ? configManager.getRawMessage("gui.archives.reported_line")
            : configManager.getRawMessage("gui.archives.expiry_line", "%days%", configManager.count("day", mailManager.daysLeft(mail)));
    }

    // ------------------------------------------------------------------ écrire

    /** Choix du destinataire : les membres de l'île, puis les autres joueurs connectés. */
    public void openWrite(Player viewer, int askedPage) {
        List<Recipient> members = Island.otherMembers(viewer.getUniqueId(), plugin.getLogger());
        List<Contact> contacts = contacts(viewer, members);
        List<Integer> slots = configManager.getSlots("gui.write.slots");
        int pages = pages(contacts.size(), slots.size());
        int page = clamp(askedPage, pages);

        MailMenu menu = menu(configManager.getRawMessage("gui.write.title", page(page, pages)));
        fillPage(slots, contacts, page, (slot, contact) -> menu.set(slot, contactItem(contact), (player, click) -> {
            if (mailManager.isRefused(player, contact.recipient())) return;
            plugin.getMailDialogs().compose(player, contact.recipient());
        }));
        if (contacts.isEmpty()) {
            button(menu, "gui.write.empty_item", null);
        }
        back(menu, () -> openBox(viewer, viewer.getUniqueId(), 1));
        arrows(menu, page, pages, target -> openWrite(viewer, target));
        if (!members.isEmpty()) {
            button(menu, "gui.write.island_item", (player, click) -> plugin.getMailDialogs().composeToIsland(player),
                "%members%", configManager.count("member", members.size()));
        }
        button(menu, "gui.write.name_item", (player, click) -> plugin.getMailDialogs().composeToName(player));
        show(viewer, menu, slots);
    }

    private static List<Contact> contacts(Player viewer, List<Recipient> members) {
        List<Contact> contacts = new ArrayList<>();
        Set<UUID> known = new HashSet<>();
        known.add(viewer.getUniqueId());
        for (Recipient member : members) {
            Player online = Bukkit.getPlayer(member.uuid());
            if (known.add(member.uuid())) {
                contacts.add(new Contact(member, true, online != null && viewer.canSee(online)));
            }
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (viewer.canSee(online) && known.add(online.getUniqueId())) {
                contacts.add(new Contact(new Recipient(online.getUniqueId(), online.getName()), false, true));
            }
        }
        sort(contacts);
        return contacts;
    }

    /** Membres de l'île d'abord, connectés avant les absents, puis par pseudo. */
    static void sort(List<Contact> contacts) {
        contacts.sort(Comparator.comparing((Contact contact) -> !contact.member()).thenComparing(contact -> !contact.online())
            .thenComparing(contact -> contact.recipient().name().toLowerCase(Locale.ROOT)));
    }

    private ItemStack contactItem(Contact contact) {
        String state = "gui.write.head_item." + (contact.member() ? "member_" : "") + (contact.online() ? "online" : "offline") + "_line";
        String name = contact.recipient().name();
        return new ItemBuilder(Heads.of(contact.recipient().uuid(), name))
            .setName(configManager.getRawMessage("gui.write.head_item.name", "%player%", name))
            .setLore(configManager.getFormattedLore("gui.write.head_item.lore", "%state%", configManager.getRawMessage(state)))
            .build();
    }

    // ------------------------------------------------------------------ mails signalés

    /** Mails signalés que le staff n'a pas encore lus, du plus ancien signalement au plus récent. */
    public void openReports(Player viewer, int askedPage) {
        mailManager.loadOpenReports(reports -> {
            if (!SHMails.isHere(viewer)) return;
            List<Integer> slots = configManager.getSlots("gui.mail_slots");
            int pages = pages(reports.size(), slots.size());
            int page = clamp(askedPage, pages);
            MailMenu menu = menu(configManager.getRawMessage("gui.reports.title", page(page, pages)));
            fillPage(slots, reports, page, (slot, report) -> menu.set(slot,
                mailItem(report.mail(), "gui.reports.lore", nameOr(report.recipientName()), null),
                (player, click) -> clickReport(player, report.mail(), menu, slot, page, click)));
            if (reports.isEmpty()) {
                button(menu, "gui.reports.empty_item", null);
            }
            button(menu, "gui.close_item", (player, click) -> {
                player.closeInventory();
                configManager.playSound(player, "gui_close");
            });
            arrows(menu, page, pages, target -> openReports(viewer, target));
            show(viewer, menu, slots);
        }, () -> fail(viewer, "error_occurred"));
    }

    private void clickReport(Player player, Mail mail, MailMenu menu, int slot, int page, ClickType click) {
        if (!player.hasPermission(REPORTS_PERMISSION)) return;
        if (click == ClickType.LEFT) {
            String command = configManager.getReportClickCommand().replace("%auteur%", mail.getSenderName());
            if (!command.isEmpty()) {
                configManager.playSound(player, "gui_page");
                player.closeInventory();
                player.performCommand(command);
            }
        } else if (click == ClickType.RIGHT) {
            menu.clear(slot);
            mailManager.closeReport(mail, () -> {
                configManager.send(player, "report_closed");
                configManager.playSound(player, "report_closed");
                openReports(player, page);
            });
        }
    }

    // ------------------------------------------------------------------ outils des pages

    private interface Placer<T> {
        void place(int slot, T element);
    }

    private static <T> void fillPage(List<Integer> slots, List<T> elements, int page, Placer<T> placer) {
        int first = (page - 1) * slots.size();
        for (int i = 0; i < slots.size() && first + i < elements.size(); i++) {
            placer.place(slots.get(i), elements.get(first + i));
        }
    }

    static int pages(int elements, int perPage) {
        return perPage <= 0 ? 1 : Math.max(1, (elements + perPage - 1) / perPage);
    }

    private static int clamp(int page, int pages) {
        return Math.max(1, Math.min(page, pages));
    }

    private static String[] page(int page, int pages) {
        return new String[]{"%page%", String.valueOf(page), "%max_pages%", String.valueOf(pages)};
    }

    private MailMenu menu(String title) {
        return new MailMenu(configManager.getGuiSize(), title);
    }

    /** Pose un bouton de config.yml, s'il est allumé ; sans action, c'est une simple information. */
    private void button(MailMenu menu, String path, MailMenu.Action action, String... replacements) {
        int slot = configManager.getSlot(path);
        if (slot < 0) return;
        menu.set(slot, new ItemBuilder(configManager.getMaterial(path + ".material"))
            .setName(configManager.getRawMessage(path + ".name", replacements))
            .setLore(configManager.getFormattedLore(path + ".lore", replacements)).build(), action);
    }

    private void arrows(MailMenu menu, int page, int pages, IntConsumer open) {
        if (page > 1) {
            button(menu, "gui.previous_page_item", turn(open, page - 1), "%previous_page%", String.valueOf(page - 1));
        }
        if (page < pages) {
            button(menu, "gui.next_page_item", turn(open, page + 1), "%next_page%", String.valueOf(page + 1));
        }
    }

    private MailMenu.Action turn(IntConsumer open, int page) {
        return (player, click) -> {
            configManager.playSound(player, "gui_page");
            open.accept(page);
        };
    }

    /** « Retour », à la place du bouton Fermer de la boîte. */
    private void back(MailMenu menu, Runnable open) {
        button(menu, "gui.back_item", (player, click) -> {
            configManager.playSound(player, "gui_page");
            open.run();
        });
    }

    /** Remplit les cases vides de vitres (sauf celles des mails), puis ouvre le menu au tick suivant. */
    private void show(Player viewer, MailMenu menu, Collection<Integer> contentSlots) {
        if (contentSlots.isEmpty()) {
            plugin.getLogger().severe("Aucune case pour les mails ou les joueurs dans config.yml (gui.mail_slots, gui.write.slots).");
        }
        if (configManager.isFillerEnabled()) {
            ItemStack filler = new ItemBuilder(configManager.getMaterial("gui.filler_item.material"))
                .setName(configManager.getRawMessage("gui.filler_item.name")).build();
            Set<Integer> kept = new HashSet<>(contentSlots);
            for (int slot = 0; slot < menu.getInventory().getSize(); slot++) {
                if (!kept.contains(slot) && menu.getInventory().getItem(slot) == null) {
                    menu.getInventory().setItem(slot, filler);
                }
            }
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (SHMails.isHere(viewer)) {
                viewer.openInventory(menu.getInventory());
            }
        });
    }

    private String name(UUID uuid) {
        return nameOr(Bukkit.getOfflinePlayer(uuid).getName());
    }

    private String nameOr(String name) {
        return name != null ? name : configManager.getRawMessage("unknown_name");
    }

    private void fail(Player player, String message, String... replacements) {
        configManager.send(player, message, replacements);
        configManager.playSound(player, "action_error");
    }

    // ------------------------------------------------------------------ boîtes consultées par le staff

    /** Le menu est fermé, ou le joueur parti : la boîte d'un autre joueur qu'il consultait peut quitter la mémoire. */
    public void clearViewerContext(UUID viewerId) {
        UUID owner = viewingMailboxOwner.remove(viewerId);
        if (owner != null) {
            mailManager.releaseIfUnused(owner);
        }
    }

    public boolean isViewedByAdmin(UUID mailOwnerUUID) {
        return viewingMailboxOwner.containsValue(mailOwnerUUID);
    }
}
