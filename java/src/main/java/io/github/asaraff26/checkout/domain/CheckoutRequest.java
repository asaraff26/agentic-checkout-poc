package io.github.asaraff26.checkout.domain;

import java.util.List;
import java.util.Map;

/**
 * What either front door hands to the checkout core.
 *
 * @param signals        risk signals: ip_country, attempts_last_hour, ...
 * @param mandate        AP2 mandate; required on the agent channel, null for humans
 * @param idempotencyKey replaying the same key returns the same order; may be null
 */
public record CheckoutRequest(List<CartLine> lines, Customer customer, PaymentMethod paymentMethod,
                              Address shippingAddress, Address billingAddress, Channel channel,
                              Map<String, Object> signals, Mandate mandate, String idempotencyKey) {

    /** A human-channel request with no extra signals. */
    public static CheckoutRequest human(List<CartLine> lines, Customer customer, PaymentMethod payment, Address address) {
        return new CheckoutRequest(lines, customer, payment, address, address, Channel.HUMAN, Map.of(), null, null);
    }

    public CheckoutRequest withSignals(Map<String, Object> newSignals) {
        return new CheckoutRequest(lines, customer, paymentMethod, shippingAddress, billingAddress, channel,
                newSignals, mandate, idempotencyKey);
    }

    public CheckoutRequest withIdempotencyKey(String key) {
        return new CheckoutRequest(lines, customer, paymentMethod, shippingAddress, billingAddress, channel,
                signals, mandate, key);
    }

    public CheckoutRequest viaAgent(Mandate newMandate) {
        return new CheckoutRequest(lines, customer, paymentMethod, shippingAddress, billingAddress, Channel.AGENT,
                signals, newMandate, idempotencyKey);
    }
}
