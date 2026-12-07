package dev.aktus.coresmp.core.dialog;

import java.util.Map;

/** Input values that already passed the router's checks (types, lengths, ranges, allowed options). */
public final class DialogResponse {

    static final DialogResponse EMPTY = new DialogResponse(Map.of());

    private final Map<String, Object> values;

    DialogResponse(final Map<String, Object> values) {
        this.values = Map.copyOf(values);
    }

    /** Text or choice id; empty string if absent. */
    public String text(final String key) {
        return values.get(key) instanceof String s ? s : "";
    }

    public boolean toggle(final String key) {
        return values.get(key) instanceof Boolean b && b;
    }

    public float number(final String key) {
        return values.get(key) instanceof Float f ? f : 0f;
    }

    public boolean has(final String key) {
        return values.containsKey(key);
    }
}
