package io.github.asaraff26.checkout.steps;

import io.github.asaraff26.checkout.Settings;
import io.github.asaraff26.checkout.decisions.DecisionClient;
import io.github.asaraff26.checkout.decisions.DecisionResult;
import io.github.asaraff26.checkout.decisions.Question;
import io.github.asaraff26.checkout.domain.Order;
import io.github.asaraff26.checkout.domain.StepRecord;
import io.github.asaraff26.checkout.domain.Version;
import io.github.asaraff26.checkout.frontdoor.MandateVerifier;
import io.github.asaraff26.checkout.services.Services;

import java.util.Map;
import java.util.Optional;

/** Shared plumbing for the eight steps: settings, services, AI decision tasks, and the audit trail. */
public final class StepContext {
    public final Settings settings;
    public final Services services;
    public final MandateVerifier mandates;
    private final DecisionClient decisions;

    private boolean aiUsed;
    private boolean aiFallback;
    private String aiSource = "";
    private int tokensIn;
    private int tokensOut;

    public StepContext(Settings settings, Services services, MandateVerifier mandates, DecisionClient decisions) {
        this.settings = settings;
        this.services = services;
        this.mandates = mandates;
        this.decisions = decisions;
    }

    /**
     * One AI decision task, or empty when the rules should decide.
     *
     * <p>Empty means: this is version A, or the call failed, or an answer was below the confidence
     * threshold. Tokens are metered either way.
     */
    public Optional<DecisionResult> ask(String state, Map<String, Question> questions, Map<String, Object> facts) {
        if (settings.version() != Version.B || decisions == null) {
            return Optional.empty();
        }
        aiUsed = true;
        aiSource = decisions.name();
        DecisionResult result;
        try {
            result = decisions.ask(state, questions, facts);
        } catch (RuntimeException err) { // timeout, network, bad response: never break the checkout
            aiFallback = true;
            return Optional.empty();
        }
        tokensIn = result.usage().inputTokens();
        tokensOut = result.usage().outputTokens();
        boolean lowConfidence = result.answers().values().stream()
                .anyMatch(answer -> answer.confidence() < settings.minConfidence());
        if (lowConfidence) {
            aiFallback = true;
            return Optional.empty();
        }
        return Optional.of(result);
    }

    public void record(Order order, String step, String outcome, String note, long startedNanos) {
        double latencyMs = (System.nanoTime() - startedNanos) / 1_000_000.0;
        order.trace.add(new StepRecord(step, outcome, note, aiUsed, aiSource, aiFallback, tokensIn, tokensOut, latencyMs));
        aiUsed = false;
        aiFallback = false;
        aiSource = "";
        tokensIn = 0;
        tokensOut = 0;
    }
}
