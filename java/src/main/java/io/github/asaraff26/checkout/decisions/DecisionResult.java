package io.github.asaraff26.checkout.decisions;

import java.util.Map;

public record DecisionResult(Map<String, Answer> answers, Usage usage, String source) {

    public record Usage(int inputTokens, int outputTokens) {
    }
}
