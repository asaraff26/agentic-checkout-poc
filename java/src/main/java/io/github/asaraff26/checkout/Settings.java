package io.github.asaraff26.checkout;

import io.github.asaraff26.checkout.domain.Version;

/**
 * Settings for the POC. {@link #defaults()} runs with no setup.
 *
 * @param decisionBackend    "stub" or "jev"
 * @param maxOrderCents      hard eligibility limit (step 2)
 * @param minConfidence      below this an AI answer is ignored and the rules decide
 * @param priceInPerMillion  dollars per million input tokens, for the scorecard
 * @param priceOutPerMillion dollars per million output tokens
 * @param ap2DevKey          dev-only key for signing test AP2 mandates; real AP2 uses verifiable credentials
 */
public record Settings(Version version, String decisionBackend, String merchantId, String currency,
                       long maxOrderCents, double minConfidence, int recommendationCount,
                       double priceInPerMillion, double priceOutPerMillion, String ap2DevKey) {

    public static Settings defaults() {
        // Jev prices from the design doc (Oct 2026): $0.042 per million input tokens, output free.
        return new Settings(Version.B, "stub", "merchant_demo", "USD", 500_000, 0.6, 4, 0.042, 0.0,
                "dev-only-not-a-secret");
    }

    public static Settings fromEnv() {
        Settings d = defaults();
        return new Settings(
                Version.valueOf(env("CHECKOUT_VERSION", "B").toUpperCase()),
                env("DECISION_BACKEND", d.decisionBackend).toLowerCase(),
                env("MERCHANT_ID", d.merchantId), d.currency, d.maxOrderCents, d.minConfidence,
                d.recommendationCount, d.priceInPerMillion, d.priceOutPerMillion,
                env("AP2_DEV_KEY", d.ap2DevKey));
    }

    public Settings withVersion(Version newVersion) {
        return new Settings(newVersion, decisionBackend, merchantId, currency, maxOrderCents, minConfidence,
                recommendationCount, priceInPerMillion, priceOutPerMillion, ap2DevKey);
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
