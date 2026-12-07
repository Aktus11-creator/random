package dev.aktus.coresmp.core.dialog;

import net.kyori.adventure.text.Component;

import java.util.List;

/**
 * Server-side description of one dialog input. The router builds the client widget from it and later checks
 * the client's answer against it, so limits here are enforced even if a modified client ignores them.
 */
public sealed interface DialogInputSpec {

    String key();

    /** Free text, at most {@code maxLength} characters, never containing control characters. */
    record Text(String key, Component label, String initial, int maxLength, int width) implements DialogInputSpec {
        public Text {
            if (maxLength < 1) {
                throw new IllegalArgumentException("maxLength");
            }
            if (initial.length() > maxLength) {
                initial = initial.substring(0, maxLength);
            }
        }
    }

    /** A slider from {@code min} to {@code max} in steps of {@code step}. */
    record Number(String key, Component label, float min, float max, float step, float initial, int width)
        implements DialogInputSpec {
        public Number {
            if (!(max > min) || !(step > 0)) {
                throw new IllegalArgumentException("bad range");
            }
            initial = Math.clamp(initial, min, max);
        }
    }

    record Toggle(String key, Component label, boolean initial) implements DialogInputSpec {
    }

    /** One of a fixed set of options. Only the listed ids are accepted back. */
    record Choice(String key, Component label, List<Option> options, String initial, int width)
        implements DialogInputSpec {
        public Choice {
            if (options.isEmpty()) {
                throw new IllegalArgumentException("no options");
            }
            options = List.copyOf(options);
        }

        public boolean accepts(final String id) {
            for (final Option option : options) {
                if (option.id().equals(id)) {
                    return true;
                }
            }
            return false;
        }
    }

    record Option(String id, Component display) {
    }

    static Text text(final String key, final Component label, final String initial, final int maxLength) {
        return new Text(key, label, initial, maxLength, 200);
    }

    static Number number(final String key, final Component label, final float min, final float max, final float step,
                         final float initial) {
        return new Number(key, label, min, max, step, initial, 200);
    }

    static Toggle toggle(final String key, final Component label, final boolean initial) {
        return new Toggle(key, label, initial);
    }

    static Choice choice(final String key, final Component label, final List<Option> options, final String initial) {
        return new Choice(key, label, options, initial, 200);
    }
}
