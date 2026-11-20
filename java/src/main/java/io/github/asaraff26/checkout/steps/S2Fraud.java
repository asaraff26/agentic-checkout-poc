package io.github.asaraff26.checkout.steps;

import io.github.asaraff26.checkout.decisions.Kind;
import io.github.asaraff26.checkout.decisions.Question;
import io.github.asaraff26.checkout.domain.Channel;
import io.github.asaraff26.checkout.domain.FraudVerdict;
import io.github.asaraff26.checkout.domain.Order;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Step 2: payment eligibility and fraud check. Hybrid.
 *
 * <p>Hard checks (token present, order limit, mandate valid) are always code. Fraud risk is rules
 * in version A and an AI decision task in version B, with the rules as the fallback. This is the
 * only AI call on the critical path.
 */
public final class S2Fraud implements Step {

    static final Map<String, Question> QUESTIONS = Map.of(
            "fraudulent", new Question(Kind.NOUL, "Is this order fraudulent?", Map.of(
                    "true", "The signals point to a stolen card or account takeover.",
                    "false", "The order looks like a normal purchase by the account owner.")),
            "fraud_action", new Question(Kind.CHOICE, "What should happen to this order?", Map.of(
                    "approve", "Low risk; let it through.",
                    "review", "Unclear; hold for a human reviewer.",
                    "decline", "High risk; refuse the order.")));

    @Override
    public String name() {
        return "2_eligibility_fraud";
    }

    @Override
    public String run(Order order, StepContext ctx) {
        var request = order.request;
        String token = request.paymentMethod().token();
        if (token == null || token.isBlank()) {
            throw new StepFailed("no payment token");
        }
        if (order.subtotalCents > ctx.settings.maxOrderCents()) {
            throw new StepFailed("order exceeds the limit");
        }
        if (request.channel() == Channel.AGENT) {
            List<String> problems = ctx.mandates.problems(request.mandate(), order.subtotalCents);
            if (!problems.isEmpty()) {
                throw new StepFailed(String.join("; ", problems));
            }
        }

        Map<String, Object> facts = fraudFacts(order);
        var result = ctx.ask("Order risk signals: " + facts, QUESTIONS, facts);
        if (result.isEmpty()) {
            order.fraudVerdict = rulesVerdict(facts);
            return "rules: " + order.fraudVerdict.name().toLowerCase();
        }
        order.fraudVerdict = FraudVerdict.valueOf(result.get().answers().get("fraud_action").asString().toUpperCase());
        double pFraud = result.get().answers().get("fraudulent").probabilities().getOrDefault("true", 0.0);
        return String.format("ai: %s (p_fraud=%.2f)", order.fraudVerdict.name().toLowerCase(), pFraud);
    }

    public static Map<String, Object> fraudFacts(Order order) {
        var r = order.request;
        String billingCountry = r.billingAddress().country();
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("order_value_cents", order.subtotalCents);
        facts.put("account_age_days", r.customer().accountAgeDays());
        facts.put("order_count", r.customer().orderCount());
        facts.put("billing_country", billingCountry);
        facts.put("ip_country", r.signals().getOrDefault("ip_country", billingCountry));
        facts.put("attempts_last_hour", r.signals().getOrDefault("attempts_last_hour", 0));
        facts.put("channel", r.channel().name().toLowerCase());
        facts.put("human_present", r.mandate() == null || r.mandate().humanPresent());
        return facts;
    }

    /** The baseline fraud rules (version A, and the fallback in version B). */
    public static FraudVerdict rulesVerdict(Map<String, Object> facts) {
        int score = 0;
        if (!facts.get("ip_country").equals(facts.get("billing_country"))) {
            score += 40;
        }
        if (((Number) facts.get("attempts_last_hour")).intValue() >= 3) {
            score += 40;
        }
        if (((Number) facts.get("account_age_days")).intValue() < 7
                && ((Number) facts.get("order_value_cents")).longValue() > 50_000) {
            score += 30;
        }
        if ("agent".equals(facts.get("channel")) && Boolean.FALSE.equals(facts.get("human_present"))) {
            score += 10;
        }
        return score >= 70 ? FraudVerdict.DECLINE : score >= 40 ? FraudVerdict.REVIEW : FraudVerdict.APPROVE;
    }
}
