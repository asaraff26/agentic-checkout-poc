package io.github.asaraff26.checkout.decisions;

import java.util.Map;

/**
 * A typed answer.
 *
 * @param value         Boolean for NOUL, String for CHOICE, Double for SCORE
 * @param probabilities for NOUL, "true" holds P(true); for CHOICE, one entry per option
 */
public record Answer(Object value, double confidence, Map<String, Double> probabilities) {

    public Answer(Object value, double confidence) {
        this(value, confidence, Map.of());
    }

    public boolean asBoolean() {
        return (Boolean) value;
    }

    public String asString() {
        return (String) value;
    }

    public double asDouble() {
        return ((Number) value).doubleValue();
    }
}
