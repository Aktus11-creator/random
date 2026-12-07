package dev.aktus.coresmp.core.dialog;

import dev.aktus.coresmp.core.message.Messages;
import dev.aktus.coresmp.core.scheduler.Tasks;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The one place that shows dialogs and receives their answers.
 *
 * <p>Every button becomes a custom click action with id {@code coresmp:d/<token>/<button>}. The token is
 * random per opened dialog and stored server-side together with the {@link DialogView}. An answer is only
 * accepted if:</p>
 * <ul>
 *   <li>it comes from the game connection of the player the dialog was shown to,</li>
 *   <li>its token is the player's CURRENT dialog (opening a new dialog invalidates the old one),</li>
 *   <li>it is not older than the configured timeout,</li>
 *   <li>the button id exists in that dialog, and</li>
 *   <li>every input value passes the server-side {@link DialogInputSpec} checks.</li>
 * </ul>
 * <p>A dialog can be answered once; replays and double clicks are ignored.</p>
 */
public final class DialogRouter implements Listener {

    private static final String NAMESPACE = "coresmp";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HexFormat HEX = HexFormat.of();

    private record Session(String token, DialogView view, long expiresAt) {
    }

    private final Tasks tasks;
    private final Messages messages;
    private final Logger logger;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private volatile long timeoutMillis;

    public DialogRouter(final Tasks tasks, final Messages messages, final Logger logger, final int timeoutSeconds) {
        this.tasks = tasks;
        this.messages = messages;
        this.logger = logger;
        setTimeout(timeoutSeconds);
    }

    public void setTimeout(final int seconds) {
        this.timeoutMillis = seconds * 1000L;
    }

    /** Shows {@code view} to the player, replacing any open CoreSMP dialog. Main thread. */
    public void open(final Player player, final DialogView view) {
        final byte[] bytes = new byte[12];
        RANDOM.nextBytes(bytes);
        final String token = HEX.formatHex(bytes);
        final Dialog dialog = build(view, token);
        sessions.put(player.getUniqueId(), new Session(token, view, System.currentTimeMillis() + timeoutMillis));
        // A chest GUI and a dialog cannot be open together; close the GUI so its close logic runs first.
        if (player.getOpenInventory().getType() != org.bukkit.event.inventory.InventoryType.CRAFTING) {
            player.closeInventory();
        }
        player.showDialog(dialog);
    }

    /** Forgets and closes the player's CoreSMP dialog, if any. */
    public void close(final Player player) {
        if (sessions.remove(player.getUniqueId()) != null) {
            player.closeDialog();
        }
    }

    public void closeAll() {
        for (final Player player : Bukkit.getOnlinePlayers()) {
            close(player);
        }
        sessions.clear();
    }

    @EventHandler
    public void onQuit(final PlayerQuitEvent event) {
        sessions.remove(event.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------------------------------------------------
    // Building
    // ------------------------------------------------------------------------------------------------------------

    private static Dialog build(final DialogView view, final String token) {
        final List<DialogBody> body = new ArrayList<>();
        for (final DialogView.BodySpec spec : view.body) {
            switch (spec) {
                case DialogView.TextBody text -> body.add(DialogBody.plainMessage(text.text(), 300));
                case DialogView.ItemBody item -> body.add(DialogBody.item(item.item())
                    .description(item.description() == null ? null : DialogBody.plainMessage(item.description()))
                    .build());
            }
        }
        final List<DialogInput> inputs = new ArrayList<>();
        for (final DialogInputSpec spec : view.inputs) {
            inputs.add(switch (spec) {
                case DialogInputSpec.Text t -> DialogInput.text(t.key(), t.label())
                    .initial(t.initial()).maxLength(t.maxLength()).width(t.width()).build();
                case DialogInputSpec.Number n -> DialogInput.numberRange(n.key(), n.label(), n.min(), n.max())
                    .step(n.step()).initial(n.initial()).width(n.width()).build();
                case DialogInputSpec.Toggle b -> DialogInput.bool(b.key(), b.label()).initial(b.initial()).build();
                case DialogInputSpec.Choice c -> {
                    final List<SingleOptionDialogInput.OptionEntry> entries = new ArrayList<>();
                    for (final DialogInputSpec.Option option : c.options()) {
                        entries.add(SingleOptionDialogInput.OptionEntry.create(
                            option.id(), option.display(), option.id().equals(c.initial())));
                    }
                    yield DialogInput.singleOption(c.key(), c.label(), entries).width(c.width()).build();
                }
            });
        }
        final DialogBase base = DialogBase.builder(view.title)
            .canCloseWithEscape(view.closeWithEscape)
            .pause(false)
            .afterAction(DialogBase.DialogAfterAction.CLOSE)
            .body(body)
            .inputs(inputs)
            .build();

        final List<ActionButton> buttons = new ArrayList<>();
        for (final DialogView.ButtonSpec spec : view.buttons) {
            buttons.add(button(spec, token));
        }
        final DialogType type = switch (view.layout) {
            case CONFIRMATION -> DialogType.confirmation(buttons.get(0), buttons.get(1));
            case BUTTONS -> DialogType.multiAction(buttons)
                .exitAction(view.exit == null ? null : button(view.exit, token))
                .columns(view.columns)
                .build();
        };
        return Dialog.create(factory -> factory.empty().base(base).type(type));
    }

    private static ActionButton button(final DialogView.ButtonSpec spec, final String token) {
        return ActionButton.builder(spec.label())
            .tooltip(spec.tooltip())
            .width(spec.width())
            .action(DialogAction.customClick(Key.key(NAMESPACE, "d/" + token + "/" + spec.id()), null))
            .build();
    }

    // ------------------------------------------------------------------------------------------------------------
    // Answers
    // ------------------------------------------------------------------------------------------------------------

    @EventHandler
    public void onCustomClick(final PlayerCustomClickEvent event) {
        final Key id = event.getIdentifier();
        if (!NAMESPACE.equals(id.namespace())) {
            return;
        }
        if (!(event.getCommonConnection() instanceof PlayerGameConnection connection)) {
            return; // e.g. the configuration phase: we never show dialogs there
        }
        final Player player = connection.getPlayer();
        final String[] parts = id.value().split("/", -1);
        if (parts.length != 3 || !parts[0].equals("d")) {
            return;
        }
        final UUID uuid = player.getUniqueId();
        final Session session = sessions.get(uuid);
        if (session == null || !session.token().equals(parts[1])) {
            // An old dialog, a dialog of someone else, or a forged id.
            tasks.sync(() -> messages.send(player, "general.dialog-expired"));
            return;
        }
        if (System.currentTimeMillis() > session.expiresAt()) {
            sessions.remove(uuid, session);
            tasks.sync(() -> messages.send(player, "general.dialog-expired"));
            return;
        }
        final DialogView.ButtonSpec button = session.view().button(parts[2]);
        if (button == null) {
            return;
        }
        // One answer per dialog: whoever removes the session first wins, everything else is a replay.
        if (!sessions.remove(uuid, session)) {
            return;
        }
        final DialogResponse response;
        if (button.submitsInputs()) {
            response = validate(session.view().inputs, event.getDialogResponseView());
            if (response == null) {
                tasks.sync(() -> messages.send(player, "general.dialog-invalid"));
                return;
            }
        } else {
            response = DialogResponse.EMPTY;
        }
        final DialogClick click = new DialogClick(player, button.id(), response);
        tasks.sync(() -> {
            if (!player.isOnline()) {
                return;
            }
            try {
                session.view().handler.accept(click);
            } catch (final RuntimeException e) {
                logger.log(Level.SEVERE, "Dialog handler failed for " + player.getName(), e);
                messages.send(player, "general.internal-error");
            }
        });
    }

    /** Checks every input against its spec. Returns null if anything is missing or out of bounds. */
    static DialogResponse validate(final List<DialogInputSpec> specs, final DialogResponseView view) {
        if (specs.isEmpty()) {
            return DialogResponse.EMPTY;
        }
        if (view == null) {
            return null;
        }
        final Map<String, Object> values = new HashMap<>();
        for (final DialogInputSpec spec : specs) {
            switch (spec) {
                case DialogInputSpec.Text t -> {
                    final String value = view.getText(t.key());
                    if (value == null || value.length() > t.maxLength() || hasControlChars(value)) {
                        return null;
                    }
                    values.put(t.key(), value.strip());
                }
                case DialogInputSpec.Number n -> {
                    final Float value = view.getFloat(n.key());
                    if (value == null || !Float.isFinite(value)
                        || value < n.min() - 1e-4f || value > n.max() + 1e-4f) {
                        return null;
                    }
                    final float steps = Math.round((value - n.min()) / n.step());
                    values.put(n.key(), Math.clamp(n.min() + steps * n.step(), n.min(), n.max()));
                }
                case DialogInputSpec.Toggle b -> {
                    final Boolean value = view.getBoolean(b.key());
                    if (value == null) {
                        return null;
                    }
                    values.put(b.key(), value);
                }
                case DialogInputSpec.Choice c -> {
                    final String value = view.getText(c.key());
                    if (value == null || !c.accepts(value)) {
                        return null;
                    }
                    values.put(c.key(), value);
                }
            }
        }
        return new DialogResponse(values);
    }

    private static boolean hasControlChars(final String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }
}
