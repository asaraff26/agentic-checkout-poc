package io.github.asaraff26.checkout.decisions;

import java.util.Map;

/**
 * One typed question for the decision model.
 *
 * @param criteria option (or scale point) to its description, in order
 */
public record Question(Kind kind, String instructions, Map<String, String> criteria) {
}
