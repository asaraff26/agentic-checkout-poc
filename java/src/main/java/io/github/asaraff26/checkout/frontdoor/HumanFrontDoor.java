package io.github.asaraff26.checkout.frontdoor;

import io.github.asaraff26.checkout.CheckoutOrchestrator;
import io.github.asaraff26.checkout.domain.Address;
import io.github.asaraff26.checkout.domain.CartLine;
import io.github.asaraff26.checkout.domain.Channel;
import io.github.asaraff26.checkout.domain.CheckoutRequest;
import io.github.asaraff26.checkout.domain.Customer;
import io.github.asaraff26.checkout.domain.Order;
import io.github.asaraff26.checkout.domain.PaymentMethod;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Front door H: a person on the web or app submits their cart.
 *
 * <p>Framework-free on purpose. TODO: expose as {@code POST /checkout} (Spring Boot controller or
 * similar) with an Idempotency-Key header.
 */
public final class HumanFrontDoor {
    private final CheckoutOrchestrator orchestrator;

    public HumanFrontDoor(CheckoutOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    public Map<String, Object> checkout(List<CartLine> lines, Customer customer, PaymentMethod payment,
                                        Address shipping, Address billing, Map<String, Object> signals,
                                        String idempotencyKey) {
        Order order = orchestrator.run(new CheckoutRequest(lines, customer, payment, shipping, billing,
                Channel.HUMAN, signals, null, idempotencyKey));
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("order_id", order.id);
        response.put("status", order.status.name().toLowerCase());
        response.put("message", order.failure);
        response.put("total_cents", order.totalCents);
        // A person gets a confirmation page; the recommendations are part of it.
        response.put("confirmation_page", Map.of("recommendations", order.recommendations));
        return response;
    }
}
