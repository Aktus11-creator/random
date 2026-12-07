package dev.aktus.coresmp.core.dialog;

import io.papermc.paper.dialog.DialogResponseView;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The router must reject anything a modified client could send that the dialog did not offer. */
class DialogValidationTest {

    /** A fake client answer. */
    private record Answer(Map<String, Object> values) implements DialogResponseView {
        @Override
        public BinaryTagHolder payload() {
            return null;
        }

        @Override
        public String getText(final String key) {
            return values.get(key) instanceof String s ? s : null;
        }

        @Override
        public Boolean getBoolean(final String key) {
            return values.get(key) instanceof Boolean b ? b : null;
        }

        @Override
        public Float getFloat(final String key) {
            return values.get(key) instanceof Float f ? f : null;
        }
    }

    private static final List<DialogInputSpec> SPECS = List.of(
        DialogInputSpec.text("name", Component.text("Name"), "", 16),
        DialogInputSpec.number("radius", Component.text("Radius"), 0, 64, 4, 0),
        DialogInputSpec.toggle("chat", Component.text("Chat"), true),
        DialogInputSpec.choice("mode", Component.text("Mode"), List.of(
            new DialogInputSpec.Option("ask", Component.text("Ask")),
            new DialogInputSpec.Option("off", Component.text("Off"))), "ask"));

    private static Map<String, Object> valid() {
        return new java.util.HashMap<>(Map.of("name", "  Base ", "radius", 31.9f, "chat", false, "mode", "off"));
    }

    private static DialogResponse check(final Map<String, Object> values) {
        return DialogRouter.validate(SPECS, new Answer(values));
    }

    @Test
    void acceptsAndNormalisesGoodAnswers() {
        final DialogResponse response = check(valid());
        assertNotNull(response);
        assertEquals("Base", response.text("name"));      // stripped
        assertEquals(32f, response.number("radius"));     // snapped to the step of 4
        assertEquals(false, response.toggle("chat"));
        assertEquals("off", response.text("mode"));
    }

    @Test
    void rejectsMissingAnswerWhenInputsExist() {
        assertNull(DialogRouter.validate(SPECS, null));
        assertTrue(DialogRouter.validate(List.of(), null) != null, "no inputs needs no answer");
    }

    @Test
    void rejectsEveryKindOfTampering() {
        final List<Map.Entry<String, Object>> tampered = List.of(
            Map.entry("name", "x".repeat(17)),          // longer than maxLength
            Map.entry("name", "bad\nname"),            // control characters
            Map.entry("radius", 65f),                    // above max
            Map.entry("radius", -1f),                    // below min
            Map.entry("radius", Float.NaN),
            Map.entry("radius", Float.POSITIVE_INFINITY),
            Map.entry("mode", "admin"),                  // an option that was never offered
            Map.entry("chat", "yes"));                   // wrong type
        for (final Map.Entry<String, Object> change : tampered) {
            final Map<String, Object> values = valid();
            values.put(change.getKey(), change.getValue());
            assertNull(check(values), "should reject " + change);
        }
        for (final String key : List.of("name", "radius", "chat", "mode")) {
            final Map<String, Object> values = valid();
            values.remove(key);
            assertNull(check(values), "should reject missing " + key);
        }
    }
}
