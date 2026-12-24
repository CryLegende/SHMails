package org.Cry_Legende.sHMails.dialog;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.sHMails.commands.MailCommand;
import org.Cry_Legende.sHMails.manager.ConfigManager;
import org.Cry_Legende.sHMails.manager.MailManager;
import org.Cry_Legende.sHMails.model.ChatPrompt;
import org.Cry_Legende.sHMails.model.Draft;
import org.Cry_Legende.sHMails.model.Mail;
import org.Cry_Legende.sHMails.model.Recipient;
import org.Cry_Legende.sHMails.utils.Island;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Ce que le plugin montre dans une fenêtre : un mail reçu et sa réponse, un mail archivé, un mail à écrire, un signalement
 * à confirmer. Un client trop ancien pour les fenêtres passe par le chat ({@code PlayerChatListener}). Les textes sont dans
 * config.yml, section dialogues.
 */
public final class MailDialogs {

    private static final String FIELD_MESSAGE = "message";
    private static final String FIELD_SUBJECT = "objet";
    private static final String FIELD_PLAYER = "joueur";
    private static final String OK = "ok";
    private static final String ARCHIVE = "archiver";
    private static final String REPORT = "signaler";
    private static final String RESTORE = "remettre";
    private static final String CLOSE = "cancel";

    private static final Pattern VARIABLE = Pattern.compile("%([a-z]+)%");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
        .character('&').hexColors().build();

    private final SHMails plugin;
    private final ConfigManager config;
    private final MailManager mails;
    /** Null si l'API des dialogues est absente du serveur : tout passe par le chat. */
    private final Forms forms;

    public MailDialogs(SHMails plugin, Forms forms) {
        this.plugin = plugin;
        this.config = plugin.getConfigManager();
        this.mails = plugin.getMailManager();
        this.forms = forms;
    }

    private boolean show(Player player, Forms.Form form) {
        return forms != null && forms.show(player, form);
    }

    private void close(Player player) {
        if (forms != null) forms.close(player);
    }

    // ------------------------------------------------------------------ mail reçu

    /** Un mail de la boîte, avec de quoi y répondre, le ranger ou le signaler. */
    public void openMail(Player viewer, UUID owner, Mail mail) {
        if (!mail.isFromPlayer() || mail.getSenderUUID().equals(viewer.getUniqueId())) {
            config.send(viewer, "reply_cannot_self");
            config.playSound(viewer, "action_error");
            return;
        }
        if (openMail(viewer, owner, mail, null, "")) {
            config.playSound(viewer, "reply_mode_enter");
            return;
        }
        ask(viewer, text -> {
            Component error = check(viewer, new Draft("", text, Draft.Kind.REPLY));
            if (error == null) reply(viewer, owner, mail, text);
            else refuseInChat(viewer, error);
        }, "reply_enter_mode", "%sender%", mail.getSenderName());
    }

    private boolean openMail(Player viewer, UUID owner, Mail mail, Component error, String typed) {
        String path = "dialogues.reponse.";
        boolean own = viewer.getUniqueId().equals(owner);
        List<Forms.Button> buttons = new ArrayList<>();
        buttons.add(button(OK, path + "envoyer"));
        buttons.add(button(ARCHIVE, path + "archiver"));
        if (own && plugin.getGuiManager().canReport(mail)) buttons.add(button(REPORT, path + "signaler"));
        // Champ sur une ligne : sous un champ haut, le client écrit le nombre de caractères, que les boutons cacheraient
        return show(viewer, new Forms.Form(body(path, error, mailValues(mail)), List.of(messageField(path, typed, false)), buttons,
            button(CLOSE, path + "fermer"), (action, values) -> {
                String text = clean(values.get(FIELD_MESSAGE));
                switch (action) {
                    case OK -> {
                        if (config.isReplyCancelWord(text)) {
                            cancelled(viewer);
                            return;
                        }
                        Component refusal = check(viewer, new Draft("", text, Draft.Kind.REPLY));
                        if (refusal != null) {
                            openMail(viewer, owner, mail, refusal, text);
                            return;
                        }
                        close(viewer);
                        reply(viewer, owner, mail, text);
                    }
                    case ARCHIVE -> {
                        plugin.getGuiManager().archive(viewer, owner, mail);
                        plugin.getGuiManager().openBox(viewer, owner, 1);
                    }
                    case REPORT -> confirmReport(viewer, mail);
                    default -> {
                        if (text.isEmpty()) close(viewer);
                        else cancelled(viewer);
                    }
                }
            }));
    }

    /** Envoie la réponse ; le mail reçu reste dans la boîte, marqué « répondu » (sauf pour un admin dans la boîte d'un autre). */
    private void reply(Player viewer, UUID owner, Mail mail, String text) {
        mails.send(viewer, List.of(new Recipient(mail.getSenderUUID(), mail.getSenderName())),
            new Draft("", text, Draft.Kind.REPLY), () -> {
                if (viewer.getUniqueId().equals(owner)) mails.markReplied(owner, mail.getMailId());
            });
    }

    /** Un mail archivé, à relire ou à remettre dans la boîte. */
    public void openArchived(Player viewer, UUID owner, Mail mail, int page) {
        String path = "dialogues.archive.";
        boolean shown = show(viewer, new Forms.Form(body(path, null, mailValues(mail)), List.of(),
            List.of(button(RESTORE, path + "remettre")), button(CLOSE, path + "retour"), (action, values) -> {
                if (action.equals(RESTORE)) {
                    plugin.getGuiManager().restore(viewer, owner, mail, page);
                } else {
                    plugin.getGuiManager().openArchives(viewer, owner, page);
                }
            }));
        if (shown) {
            config.playSound(viewer, "gui_page");
        } else {
            // Client sans fenêtres : le mail se relit dans le chat, tel qu'il a été tapé
            config.send(viewer, "archive_chat", "%sender%", mail.getSenderName(), "%date%", mails.formatDate(mail.getTimestamp()));
            viewer.sendMessage(Component.text(new Draft(mail.getSubject(), mail.getMessage(), Draft.Kind.MAIL).full()));
        }
    }

    // ------------------------------------------------------------------ mail à écrire

    /** À qui va un mail en cours d'écriture : relu au moment de l'envoi, null si une erreur a déjà été affichée. */
    private interface Target {
        List<Recipient> resolve(Map<String, String> values, Consumer<Component> refuse);
    }

    public void compose(Player author, Recipient to) {
        Map<String, Component> title = Map.of("player", Component.text(to.name()));
        if (compose(author, "joueur", title, Draft.Kind.MAIL, false, (values, refuse) -> List.of(to), null, Map.of())) return;
        ask(author, text -> sendTyped(author, List.of(to), text, Draft.Kind.MAIL), "compose_enter_mode", "%recipient%", to.name());
    }

    public void composeToIsland(Player author) {
        List<Recipient> members = Island.otherMembers(author.getUniqueId(), plugin.getLogger());
        Map<String, Component> title = Map.of("members", Component.text(config.count("member", members.size())));
        // Les membres sont relus à l'envoi : un joueur parti de l'île entre-temps ne reçoit rien
        if (compose(author, "ile", title, Draft.Kind.ISLAND, false, (values, refuse) -> islandMembers(author), null, Map.of())) return;
        ask(author, text -> {
            List<Recipient> now = islandMembers(author);
            if (now != null) sendTyped(author, now, text, Draft.Kind.ISLAND);
        }, "island_enter_mode");
    }

    private List<Recipient> islandMembers(Player author) {
        List<Recipient> members = Island.otherMembers(author.getUniqueId(), plugin.getLogger());
        if (!members.isEmpty()) return members;
        close(author);
        config.send(author, "no_island_members");
        config.playSound(author, "action_error");
        return null;
    }

    /** Le joueur tape le pseudo lui-même : utile pour quelqu'un qui n'est pas connecté. */
    public void composeToName(Player author) {
        if (!compose(author, "pseudo", Map.of(), Draft.Kind.MAIL, true, (values, refuse) -> named(author, values, refuse), null, Map.of())) {
            config.send(author, "mail_usage");
        }
    }

    private List<Recipient> named(Player author, Map<String, String> values, Consumer<Component> refuse) {
        String name = clean(values.get(FIELD_PLAYER));
        OfflinePlayer player = name.isEmpty() ? null : MailCommand.player(name);
        if (player == null || !player.isOnline() && !player.hasPlayedBefore()) {
            refuse.accept(error("joueur", Map.of("player", Component.text(name))));
            return null;
        }
        if (player.getUniqueId().equals(author.getUniqueId())) {
            refuse.accept(error("soi-meme", Map.of()));
            return null;
        }
        return List.of(new Recipient(player.getUniqueId(), player.getName() != null ? player.getName() : name));
    }

    /**
     * Fenêtre d'écriture : objet et texte ensemble, et le pseudo quand il reste à taper.
     *
     * @param title fin du chemin de son titre dans config.yml (dialogues.ecrire.titres)
     * @return faux si le joueur ne peut pas recevoir de fenêtre
     */
    private boolean compose(Player author, String title, Map<String, Component> titleValues, Draft.Kind kind, boolean askName,
                            Target target, Component error, Map<String, String> typed) {
        String path = "dialogues.ecrire.";
        List<Component> body = new ArrayList<>();
        body.add(text(path + "titres." + title, titleValues));
        if (error != null) body.add(error);
        List<Forms.Field> fields = new ArrayList<>();
        if (askName) {
            fields.add(new Forms.Field(FIELD_PLAYER, text(path + "champ-joueur", Map.of()), typed.get(FIELD_PLAYER), 16, false));
        }
        int subjectLength = config.getMaxSubjectLength();
        fields.add(new Forms.Field(FIELD_SUBJECT, text(path + "champ-objet", max(subjectLength)), typed.get(FIELD_SUBJECT), subjectLength, false));
        fields.add(messageField(path, typed.get(FIELD_MESSAGE), true));
        return show(author, new Forms.Form(body, fields, List.of(button(OK, path + "envoyer")), button(CLOSE, path + "annuler"),
            (action, values) -> {
                Draft draft = new Draft(clean(values.get(FIELD_SUBJECT)), clean(values.get(FIELD_MESSAGE)), kind);
                if (!action.equals(OK)) {
                    if (draft.text().isEmpty()) close(author);
                    else cancelled(author);
                    return;
                }
                // Une saisie refusée revient à l'écran avec la raison, sans rien perdre de ce qui a été tapé
                Consumer<Component> refuse = reason -> compose(author, title, titleValues, kind, askName, target, reason, values);
                Component refusal = check(author, draft);
                if (refusal != null) {
                    refuse.accept(refusal);
                    return;
                }
                List<Recipient> recipients = target.resolve(values, refuse);
                if (recipients == null) return;
                close(author);
                mails.send(author, recipients, draft, null);
            }));
    }

    private void sendTyped(Player author, List<Recipient> to, String text, Draft.Kind kind) {
        Draft draft = new Draft("", text, kind);
        Component error = check(author, draft);
        if (error == null) mails.send(author, to, draft, null);
        else refuseInChat(author, error);
    }

    // ------------------------------------------------------------------ signalement

    public void confirmReport(Player player, Mail mail) {
        String path = "dialogues.signaler.";
        boolean shown = show(player, new Forms.Form(body(path, null, mailValues(mail)), List.of(),
            List.of(button(OK, path + "confirmer")), button(CLOSE, path + "annuler"), (action, values) -> {
                close(player);
                if (action.equals(OK)) mails.report(player, mail.getMailId());
            }));
        if (!shown) {
            ask(player, text -> {
                if (config.isConfirmWord(text)) mails.report(player, mail.getMailId());
                else config.send(player, "reply_cancelled");
            }, "report_enter_mode", "%sender%", mail.getSenderName());
        }
    }

    // ------------------------------------------------------------------ repli par le chat

    /**
     * Attend la prochaine ligne de chat du joueur (elle ne sera pas diffusée), après lui avoir dit quoi taper. Le délai passé, il
     * le lit : sans cela, le mail qu'il finit d'écrire partirait dans le chat de tous.
     */
    private void ask(Player player, Consumer<String> onText, String message, String... replacements) {
        long time = config.getPromptMillis();
        ChatPrompt prompt = new ChatPrompt(text -> onText.accept(clean(text)), System.currentTimeMillis() + time);
        plugin.chatPrompts.put(player.getUniqueId(), prompt);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (plugin.chatPrompts.remove(player.getUniqueId(), prompt)) config.send(player, "chat_expired");
        }, time / 50);
        player.closeInventory();
        config.send(player, message, replacements);
        config.playSound(player, "reply_mode_enter");
    }

    private void refuseInChat(Player player, Component error) {
        player.sendMessage(LegacyComponentSerializer.legacySection().deserialize(config.getRawMessage("chat_error_prefix")).append(error));
        config.playSound(player, "action_error");
    }

    private void cancelled(Player player) {
        close(player);
        config.send(player, "reply_cancelled");
        config.playSound(player, "reply_mode_cancel");
    }

    // ------------------------------------------------------------------ contrôle et textes

    /** Raison pour laquelle ce mail ne peut pas partir tel quel, null s'il est bon. */
    private Component check(Player author, Draft draft) {
        if (draft.text().isEmpty()) return error("vide", Map.of());
        if (!Draft.isAllowed(draft.subject()) || !Draft.isAllowed(draft.text())) return error("caracteres", Map.of());
        if (draft.full().length() > Draft.MAX_LENGTH || draft.subject().length() > config.getMaxSubjectLength()) {
            return error("trop-long", max(Draft.MAX_LENGTH));
        }
        long wait = mails.sendWait(author);
        return wait <= 0 ? null : error("trop-vite", Map.of("time", Component.text(config.duration(wait))));
    }

    /** Texte tapé, sans espaces autour ; un retour à la ligne vaut une espace. */
    static String clean(String typed) {
        return typed == null ? "" : typed.replaceAll("[\\r\\n\\t]+", " ").strip();
    }

    private Component error(String key, Map<String, Component> values) {
        return text("dialogues.erreurs." + key, values);
    }

    private Forms.Field messageField(String path, String typed, boolean tall) {
        return new Forms.Field(FIELD_MESSAGE, text(path + "champ", max(Draft.MAX_LENGTH)), typed, Draft.MAX_LENGTH, tall);
    }

    private static Map<String, Component> max(int length) {
        return Map.of("max", Component.text(length));
    }

    private Forms.Button button(String action, String labelPath) {
        return new Forms.Button(action, text(labelPath, Map.of()));
    }

    /** Le texte et l'objet du mail sont ceux d'un joueur : affichés tels quels, jamais interprétés (pas de codes couleur). */
    private Map<String, Component> mailValues(Mail mail) {
        Map<String, Component> values = new HashMap<>();
        values.put("sender", Component.text(mail.getSenderName()));
        values.put("date", Component.text(mails.formatDate(mail.getTimestamp())));
        values.put("subject", Component.text(mail.getSubject()));
        values.put("message", mail.getMessage() == null || mail.getMessage().isEmpty()
            ? text("dialogues.message-vide", Map.of()) : Component.text(mail.getMessage()));
        return values;
    }

    /**
     * Corps d'une fenêtre : son titre, l'erreur s'il y en a une, puis les lignes de « corps ». Une ligne vide sépare deux
     * paragraphes ; la ligne de l'objet n'est là que si le mail en a un.
     */
    private List<Component> body(String path, Component error, Map<String, Component> values) {
        List<Component> body = new ArrayList<>();
        body.add(text(path + "titre", values));
        if (error != null) body.add(error);
        boolean subject = !Component.empty().equals(values.get("subject")) && !Component.text("").equals(values.get("subject"));
        List<ComponentLike> paragraph = new ArrayList<>();
        for (String line : plugin.getConfig().getStringList(path + "corps")) {
            if (line.isEmpty()) {
                if (!paragraph.isEmpty()) body.add(Component.join(JoinConfiguration.newlines(), paragraph));
                paragraph.clear();
            } else if (subject || !line.contains("%subject%")) {
                paragraph.add(render(line, values));
            }
        }
        if (!paragraph.isEmpty()) body.add(Component.join(JoinConfiguration.newlines(), paragraph));
        return body;
    }

    private Component text(String path, Map<String, Component> values) {
        String text = plugin.getConfig().getString(path);
        return render(text == null ? path : text, values);
    }

    /**
     * Texte de config.yml (codes &amp; et &amp;#RRGGBB) dont les %variables% sont remplacées en une seule fois par des
     * composants : ce qu'un joueur a écrit n'est jamais relu comme une variable.
     */
    static Component render(String template, Map<String, Component> values) {
        return LEGACY.deserialize(template).replaceText(TextReplacementConfig.builder().match(VARIABLE)
            .replacement((match, part) -> values.containsKey(match.group(1))
                ? part.content("").append(values.get(match.group(1))) : part).build());
    }
}
