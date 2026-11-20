package io.github.asaraff26.checkout.domain;

import java.time.Instant;

/**
 * Simplified AP2 mandate. Align field names with the AP2 spec before going further.
 *
 * @param type           "cart" (human present) or "intent" (human not present)
 * @param maxAmountCents cart mandate: the exact total; intent mandate: the spending limit
 */
public record Mandate(String type, String merchantId, long maxAmountCents, String currency,
                      Instant expiresAt, boolean humanPresent, String signature) {

    public Mandate withSignature(String newSignature) {
        return new Mandate(type, merchantId, maxAmountCents, currency, expiresAt, humanPresent, newSignature);
    }

    public Mandate withMaxAmountCents(long amount) {
        return new Mandate(type, merchantId, amount, currency, expiresAt, humanPresent, signature);
    }
}
