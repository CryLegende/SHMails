package org.Cry_Legende.sHMails.dialog;

import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.Cry_Legende.socle.DialogBlindness;
import org.Cry_Legende.sHMails.SHMails;
import org.Cry_Legende.socle.ViaSupport;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Fenêtres du plugin (dialogues natifs, clients 1.21.6 et plus) : des lignes de texte, des champs et des boutons.
 *
 * <p>Sécurité : un joueur n'a qu'une fenêtre en cours. Chacune porte un jeton aléatoire inscrit dans la clé de ses boutons
 * ({@code shmails:mail/<jeton>/<action>}). Un clic n'est pris en compte que si le jeton est celui de la fenêtre en cours du
 * joueur et si elle n'est pas périmée ; elle est alors retirée (usage unique) avant d'être traitée. Le traitement se fait
 * sur le fil principal. Les textes saisis sont rendus tels quels : c'est {@link MailDialogs} qui les contrôle.</p>
 */
public final class Forms implements Listener {

    /** Un champ de texte ; un champ haut accepte plusieurs lignes. */
    public record Field(String key, Component label, String initial, int maxLength, boolean tall) {
    }

    public record Button(String action, Component label) {
    }

    /** Ce que fait un bouton : il affiche autre chose (fenêtre, menu) ou appelle {@link #close}. */
    public interface Handler {
        void handle(String action, Map<String, String> values);
    }

    /**
     * @param exit bouton du bas, choisi aussi par Échap
     */
    public record Form(List<Component> body, List<Field> fields, List<Button> buttons, Button exit, Handler handler) {
    }

    private record Pending(String token, long expiresAt, Form form) {
    }

    private static final String NAMESPACE = "shmails";
    private static final String KIND = "mail";
    private static final int FIELD_HEIGHT = 70;
    private static final int MAX_COLUMNS = 3;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SHMails plugin;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
    // Dernier jeton consommé par joueur : un double clic qui arrive après le premier est ignoré sans bruit.
    private final Map<UUID, String> lastConsumed = new ConcurrentHashMap<>();

    public Forms(SHMails plugin) {
        this.plugin = plugin;
    }

    /** Ce client peut-il recevoir une fenêtre ? Sans ViaVersion, tous les clients ont la version du serveur. */
    private boolean supports(Player player) {
        FileConfiguration config = plugin.getConfig();
        if (!config.getBoolean("dialogues.actif", true)) {
            return false;
        }
        if (!Bukkit.getPluginManager().isPluginEnabled("ViaVersion")) {
            return true;
        }
        try {
            return ViaSupport.protocol(player) >= config.getInt("dialogues.min-protocol", 771);
        } catch (LinkageError e) {
            return false;
        }
    }

    /**
     * Affiche une fenêtre, à la place de celle qui est à l'écran s'il y en a une. Rend faux, sans rien afficher, si ce
     * joueur ne peut pas la recevoir (client trop ancien, dialogues coupés, erreur) : l'appelant passe alors par le chat.
     */
    public boolean show(Player player, Form form) {
        UUID id = player.getUniqueId();
        Pending state = null;
        try {
            if (!player.isOnline() || !supports(player)) {
                return false;
            }
            byte[] bytes = new byte[16];
            RANDOM.nextBytes(bytes);
            long ttl = Math.max(10L, plugin.getConfig().getLong("dialogues.expiration-secondes", 300L));
            state = new Pending(HexFormat.of().formatHex(bytes), System.currentTimeMillis() + ttl * 1000L, form);
            Dialog dialog = build(state);
            pending.put(id, state);
            // Une réponse par le chat restée en attente ne doit pas prendre la suite
            plugin.chatPrompts.remove(id);
            // Seulement si un menu est ouvert : fermer « rien » fermerait la fenêtre que celle-ci remplace
            InventoryType open = player.getOpenInventory().getType();
            if (open != InventoryType.CRAFTING && open != InventoryType.CREATIVE) {
                player.closeInventory();
            }
            plugin.getBlindness().show(player, dialog);
            return true;
        } catch (RuntimeException | LinkageError e) {
            if (state != null) pending.remove(id, state);
            plugin.getLogger().log(Level.WARNING, "Dialogue impossible pour " + player.getName() + ", repli sur le chat.", e);
            return false;
        }
    }

    private Dialog build(Pending state) {
        Form form = state.form();
        int width = width("dialogues.largeur", 250);
        List<DialogBody> body = new ArrayList<>();
        for (Component paragraph : form.body()) {
            body.add(DialogBody.plainMessage(paragraph, width));
        }
        List<DialogInput> inputs = new ArrayList<>();
        for (Field field : form.fields()) {
            String initial = field.initial() == null ? "" : field.initial();
            TextDialogInput.Builder input = DialogInput.text(field.key(), field.label()).width(width).maxLength(field.maxLength())
                .initial(initial.length() > field.maxLength() ? initial.substring(0, field.maxLength()) : initial);
            if (field.tall()) {
                input.multiline(TextDialogInput.MultilineOptions.create(null, FIELD_HEIGHT));
            }
            inputs.add(input.build());
        }
        // titre vide : l'icône d'avertissement du client reste seule sur sa ligne, le titre est la première ligne du corps
        DialogBase base = DialogBlindness.stayOpen(DialogBase.builder(Component.empty()))
            // Échap = bouton du bas : le client lance son action
            .canCloseWithEscape(true)
            .body(body)
            .inputs(inputs)
            .build();
        List<ActionButton> buttons = new ArrayList<>();
        for (Button button : form.buttons()) {
            buttons.add(button(state, button));
        }
        ActionButton exit = button(state, form.exit());
        // Un seul choix : il est à côté du bouton de sortie. Plusieurs : sur une ligne, la sortie dessous.
        return Dialog.create(factory -> factory.empty().base(base).type(buttons.size() == 1
            ? DialogType.confirmation(buttons.getFirst(), exit)
            : DialogType.multiAction(buttons, exit, Math.min(MAX_COLUMNS, buttons.size()))));
    }

    private ActionButton button(Pending state, Button button) {
        return ActionButton.builder(button.label())
            .width(width("dialogues.largeur-boutons", 120))
            .action(DialogAction.customClick(Key.key(NAMESPACE, KIND + "/" + state.token() + "/" + button.action()), null))
            .build();
    }

    /** Largeur lue en config.yml, dans les bornes acceptées par le client (1 à 1024). */
    private int width(String path, int def) {
        return Math.max(1, Math.min(1024, plugin.getConfig().getInt(path, def)));
    }

    // ------------------------------------------------------------------ clics

    @EventHandler
    public void onCustomClick(PlayerCustomClickEvent event) {
        Key id = event.getIdentifier();
        // Les clics des autres plugins ne nous concernent pas
        if (!NAMESPACE.equals(id.namespace()) || !(event.getCommonConnection() instanceof PlayerGameConnection game)) {
            return;
        }
        String[] parts = id.value().split("/", -1);
        if (parts.length != 3 || !KIND.equals(parts[0])) {
            return;
        }
        Player player = game.getPlayer();
        DialogResponseView view = event.getDialogResponseView();
        plugin.onMain(() -> click(player, parts[1], parts[2], view));
    }

    private void click(Player player, String token, String action, DialogResponseView view) {
        if (!player.isOnline()) {
            return;
        }
        UUID id = player.getUniqueId();
        Pending state = pending.get(id);
        if (state == null) {
            // Double clic déjà traité : rien à dire
            if (!token.equals(lastConsumed.get(id))) {
                // Écran resté ouvert après un rechargement ou une expiration : on le ferme
                expired(player);
            }
            return;
        }
        // Jeton d'une ancienne fenêtre : ce n'est pas celle en cours, on ignore
        if (!MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8), state.token().getBytes(StandardCharsets.UTF_8))) {
            return;
        }
        // Usage unique : un second clic ne trouvera plus rien
        pending.remove(id, state);
        lastConsumed.put(id, state.token());
        if (System.currentTimeMillis() > state.expiresAt()) {
            expired(player);
            return;
        }
        try {
            state.form().handler().handle(action, read(view, state.form().fields()));
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Erreur dans une fenêtre de " + player.getName() + " :", e);
            close(player);
            plugin.getConfigManager().send(player, "error_occurred");
        }
    }

    private void expired(Player player) {
        close(player);
        plugin.getConfigManager().send(player, "dialog_expired");
    }

    private static Map<String, String> read(DialogResponseView view, List<Field> fields) {
        Map<String, String> values = new HashMap<>();
        for (Field field : fields) {
            String value = null;
            try {
                value = view == null ? null : view.getText(field.key());
            } catch (RuntimeException ignored) {
                // champ absent de la réponse : traité comme vide
            }
            values.put(field.key(), value == null ? "" : value);
        }
        return values;
    }

    // ------------------------------------------------------------------ cycle de vie

    /** Ferme la fenêtre affichée et rend la vue au joueur. */
    public void close(Player player) {
        try {
            plugin.getBlindness().close(player);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.FINE, "Fermeture du dialogue impossible pour " + player.getName(), e);
        }
    }

    /** Départ du joueur : plus rien n'est en attente pour lui. */
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pending.remove(event.getPlayer().getUniqueId());
        lastConsumed.remove(event.getPlayer().getUniqueId());
    }

    /** Arrêt du plugin : on ne laisse aucun joueur devant une fenêtre qui ne répondra plus. */
    public void shutdown() {
        for (UUID id : List.copyOf(pending.keySet())) {
            Player player = Bukkit.getPlayer(id);
            if (player != null && player.isOnline()) {
                close(player);
            }
        }
        pending.clear();
        lastConsumed.clear();
    }
}
