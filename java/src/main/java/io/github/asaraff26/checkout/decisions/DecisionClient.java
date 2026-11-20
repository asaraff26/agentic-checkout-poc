package io.github.asaraff26.checkout.decisions;

import java.util.Map;

/**
 * The decision-task contract.
 *
 * <p>A step that needs judgment sends one state (plain text) plus named, typed questions and gets
 * typed answers back. This mirrors Jev's system_one(state, questions) call, so any model that can
 * answer the three question kinds can sit behind it.
 */
public interface DecisionClient {

    String name();

    /**
     * Answer every question about {@code state}.
     *
     * @param facts the same information as structured data. A real model ignores it; the offline
     *              stub uses it.
     * @throws RuntimeException on timeout or error; the caller falls back to rules
     */
    DecisionResult ask(String state, Map<String, Question> questions, Map<String, Object> facts);
}
