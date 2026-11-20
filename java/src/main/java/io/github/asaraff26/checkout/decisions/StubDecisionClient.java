package io.github.asaraff26.checkout.decisions;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Offline stand-in for the decision model, so the whole flow runs with no API key.
 *
 * <p>Its answers are simple rules wearing an AI costume and its token counts are estimates (about
 * 4 characters per token). Use it to test wiring, fallbacks and metering. Efficacy and cost numbers
 * only mean something once the real client is plugged in.
 */
public final class StubDecisionClient implements DecisionClient {

    @Override
    public String name() {
        return "stub";
    }

    @Override
    public DecisionResult ask(String state, Map<String, Question> questions, Map<String, Object> facts) {
        Map<String, Answer> answers = new LinkedHashMap<>();
        int tokens = estimateTokens(state);
        for (var entry : questions.entrySet()) {
            answers.put(entry.getKey(), answer(entry.getKey(), entry.getValue(), facts));
            tokens += estimateTokens(entry.getValue().instructions() + entry.getValue().criteria());
        }
        return new DecisionResult(answers, new DecisionResult.Usage(tokens, 0), name());
    }

    static int estimateTokens(String text) {
        return Math.max(1, text.length() / 4);
    }

    private static double fraudProbability(Map<String, Object> facts) {
        double p = 0.03;
        Object ip = facts.get("ip_country");
        if (ip != null && !ip.equals(facts.get("billing_country"))) {
            p += 0.35;
        }
        if (number(facts, "attempts_last_hour") >= 3) {
            p += 0.30;
        }
        if (number(facts, "account_age_days") < 7 && number(facts, "order_value_cents") > 50_000) {
            p += 0.25;
        }
        if ("agent".equals(facts.get("channel")) && Boolean.FALSE.equals(facts.get("human_present"))) {
            p += 0.10;
        }
        return Math.min(p, 0.99);
    }

    private static Answer answer(String name, Question question, Map<String, Object> facts) {
        List<?> tags = facts.get("tags") instanceof List<?> list ? list : List.of();
        switch (name) {
            case "fraudulent": {
                double p = fraudProbability(facts);
                return new Answer(p >= 0.5, Math.abs(p - 0.5) * 2, Map.of("true", p, "false", 1 - p));
            }
            case "fraud_action": {
                double p = fraudProbability(facts);
                String value = p >= 0.7 ? "decline" : p >= 0.4 ? "review" : "approve";
                return new Answer(value, 0.9, Map.of(value, 0.9));
            }
            case "address_plausible": {
                boolean ok = number(facts, "order_count") > 0;
                return new Answer(ok, 0.8, Map.of("true", ok ? 0.9 : 0.1));
            }
            case "routing_class": {
                String value = tags.contains("fragile") || tags.contains("hazmat") ? "special_handling" : "standard";
                return new Answer(value, 0.9, Map.of(value, 0.9));
            }
            case "email_variant": {
                String value = tags.contains("subscription") ? "subscription"
                        : number(facts, "order_count") == 0 ? "first_order" : "standard";
                return new Answer(value, 0.9, Map.of(value, 0.9));
            }
            default:
                break;
        }
        if (name.startsWith("rec:")) {
            // Deterministic pseudo-score in [0, 4] so re-ranking visibly changes the order.
            return new Answer((double) (name.substring(4).chars().sum() % 5), 0.7);
        }
        // Unknown question: answer with zero confidence so the caller falls back to rules.
        return switch (question.kind()) {
            case NOUL -> new Answer(false, 0.0);
            case CHOICE -> new Answer(question.criteria().keySet().iterator().next(), 0.0);
            case SCORE -> new Answer(0.0, 0.0);
        };
    }

    private static double number(Map<String, Object> facts, String key) {
        return facts.get(key) instanceof Number n ? n.doubleValue() : 0;
    }
}
