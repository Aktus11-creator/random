package dev.aktus.coresmp.core.dialog;

import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Everything needed to show one dialog and handle its answer. Build with {@link #builder(Component)} and open
 * with {@link DialogRouter#open}. Context (who to pay, which home, ...) lives in the handler's closure on the
 * server; the client only ever sends back a button id and the input values.
 */
public final class DialogView {

    /** Button ids become part of a resource key, so they are restricted to this pattern. */
    static final Pattern ACTION_ID = Pattern.compile("[a-z0-9_.-]{1,32}");

    public enum Layout {
        /** One button per row or {@code columns}; the exit button (if any) is shown at the bottom. */
        BUTTONS,
        /** Exactly two buttons: yes and no. */
        CONFIRMATION
    }

    /**
     * @param submitsInputs whether this button sends the inputs; false for Cancel/Back, which then work even
     *                      when the inputs are invalid
     */
    public record ButtonSpec(String id, Component label, Component tooltip, int width, boolean submitsInputs) {
    }

    sealed interface BodySpec {
    }

    record TextBody(Component text) implements BodySpec {
    }

    record ItemBody(ItemStack item, Component description) implements BodySpec {
    }

    final Component title;
    final List<BodySpec> body;
    final List<DialogInputSpec> inputs;
    final List<ButtonSpec> buttons;
    final ButtonSpec exit;
    final int columns;
    final boolean closeWithEscape;
    final Layout layout;
    final Consumer<DialogClick> handler;

    private DialogView(final Builder b) {
        this.title = b.title;
        this.body = List.copyOf(b.body);
        this.inputs = List.copyOf(b.inputs);
        this.buttons = List.copyOf(b.buttons);
        this.exit = b.exit;
        this.columns = b.columns;
        this.closeWithEscape = b.closeWithEscape;
        this.layout = b.layout;
        this.handler = b.handler;
    }

    ButtonSpec button(final String id) {
        for (final ButtonSpec button : buttons) {
            if (button.id().equals(id)) {
                return button;
            }
        }
        return exit != null && exit.id().equals(id) ? exit : null;
    }

    public static Builder builder(final Component title) {
        return new Builder(title);
    }

    public static final class Builder {
        private final Component title;
        private final List<BodySpec> body = new ArrayList<>();
        private final List<DialogInputSpec> inputs = new ArrayList<>();
        private final List<ButtonSpec> buttons = new ArrayList<>();
        private ButtonSpec exit;
        private int columns = 1;
        private boolean closeWithEscape = true;
        private Layout layout = Layout.BUTTONS;
        private Consumer<DialogClick> handler;

        private Builder(final Component title) {
            this.title = title;
        }

        public Builder text(final Component text) {
            body.add(new TextBody(text));
            return this;
        }

        public Builder item(final ItemStack item, final Component description) {
            body.add(new ItemBody(item.clone(), description));
            return this;
        }

        public Builder input(final DialogInputSpec input) {
            for (final DialogInputSpec existing : inputs) {
                if (existing.key().equals(input.key())) {
                    throw new IllegalArgumentException("duplicate input key " + input.key());
                }
            }
            if (!ACTION_ID.matcher(input.key()).matches()) {
                throw new IllegalArgumentException("bad input key " + input.key());
            }
            inputs.add(input);
            return this;
        }

        /** A button that submits the inputs. */
        public Builder button(final String id, final Component label) {
            return button(new ButtonSpec(id, label, null, 150, true));
        }

        public Builder button(final ButtonSpec button) {
            if (!ACTION_ID.matcher(button.id()).matches()) {
                throw new IllegalArgumentException("bad button id " + button.id());
            }
            if (buttons.stream().anyMatch(b -> b.id().equals(button.id()))) {
                throw new IllegalArgumentException("duplicate button id " + button.id());
            }
            buttons.add(button);
            return this;
        }

        /** The bottom exit button (e.g. Cancel). It never submits inputs. */
        public Builder exit(final String id, final Component label) {
            if (!ACTION_ID.matcher(id).matches()) {
                throw new IllegalArgumentException("bad exit id " + id);
            }
            this.exit = new ButtonSpec(id, label, null, 150, false);
            return this;
        }

        /** Yes/no layout. {@code no} never submits inputs. */
        public Builder confirmation(final String yesId, final Component yes, final String noId, final Component no) {
            this.layout = Layout.CONFIRMATION;
            buttons.clear();
            button(new ButtonSpec(yesId, yes, null, 150, true));
            button(new ButtonSpec(noId, no, null, 150, false));
            return this;
        }

        public Builder columns(final int columns) {
            this.columns = Math.max(1, columns);
            return this;
        }

        public Builder closeWithEscape(final boolean value) {
            this.closeWithEscape = value;
            return this;
        }

        /** Called on the main thread with every validated button press. */
        public Builder handler(final Consumer<DialogClick> handler) {
            this.handler = handler;
            return this;
        }

        public DialogView build() {
            if (handler == null) {
                throw new IllegalStateException("dialog needs a handler");
            }
            if (buttons.isEmpty()) {
                throw new IllegalStateException("dialog needs at least one button");
            }
            if (exit != null && buttons.stream().anyMatch(b -> b.id().equals(exit.id()))) {
                throw new IllegalStateException("exit id clashes with a button id");
            }
            return new DialogView(this);
        }
    }
}
