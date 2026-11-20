package io.github.asaraff26.checkout.domain;

/**
 * One line of the audit trail, and the raw material for the token scorecard.
 *
 * @param outcome    "ok", "failed" or "skipped"
 * @param aiSource   which decision client answered
 * @param aiFallback AI was tried, then the rules decided
 */
public record StepRecord(String step, String outcome, String note, boolean aiUsed, String aiSource,
                         boolean aiFallback, int tokensIn, int tokensOut, double latencyMs) {
}
