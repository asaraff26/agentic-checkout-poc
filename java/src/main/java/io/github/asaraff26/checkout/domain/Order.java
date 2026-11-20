package io.github.asaraff26.checkout.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The order as it moves through the eight steps. Mutable on purpose: each step fills in its part. */
public final class Order {
    public final String id = "ord_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    public final CheckoutRequest request;
    public OrderStatus status = OrderStatus.DRAFT;
    public String failure = "";

    public long subtotalCents;
    public long taxCents;
    public long totalCents;

    public FraudVerdict fraudVerdict;
    public String chargeId;
    public List<String> entitlements = List.of();
    public String warehouse;
    public String routingClass = "standard";
    public String emailVariant;
    public List<String> recommendations = List.of();

    public final List<StepRecord> trace = new ArrayList<>();

    public Order(CheckoutRequest request) {
        this.request = request;
        this.subtotalCents = request.lines().stream().mapToLong(CartLine::totalCents).sum();
    }

    public int tokensIn() {
        return trace.stream().mapToInt(StepRecord::tokensIn).sum();
    }

    public int tokensOut() {
        return trace.stream().mapToInt(StepRecord::tokensOut).sum();
    }
}
