package io.github.asaraff26.checkout;

import io.github.asaraff26.checkout.decisions.DecisionClient;
import io.github.asaraff26.checkout.decisions.JevDecisionClient;
import io.github.asaraff26.checkout.decisions.StubDecisionClient;
import io.github.asaraff26.checkout.domain.CheckoutRequest;
import io.github.asaraff26.checkout.domain.FraudVerdict;
import io.github.asaraff26.checkout.domain.Order;
import io.github.asaraff26.checkout.domain.OrderStatus;
import io.github.asaraff26.checkout.domain.Version;
import io.github.asaraff26.checkout.frontdoor.MandateVerifier;
import io.github.asaraff26.checkout.services.Services;
import io.github.asaraff26.checkout.steps.S1Checkout;
import io.github.asaraff26.checkout.steps.S2Fraud;
import io.github.asaraff26.checkout.steps.S3TaxAddress;
import io.github.asaraff26.checkout.steps.S4Charge;
import io.github.asaraff26.checkout.steps.S5Entitlements;
import io.github.asaraff26.checkout.steps.S6Fulfillment;
import io.github.asaraff26.checkout.steps.S7Email;
import io.github.asaraff26.checkout.steps.S8Recommendations;
import io.github.asaraff26.checkout.steps.Step;
import io.github.asaraff26.checkout.steps.StepContext;
import io.github.asaraff26.checkout.steps.StepFailed;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The deterministic checkout core: eight steps, fixed order, explicit compensation.
 *
 * <p>Both front doors end up here. AI never decides what runs next; it only answers typed questions
 * inside steps 2, 3, 6, 7 and 8 (version B).
 *
 * <p>Steps 1-6 are the critical path. Steps 7-8 run after the order is confirmed and never roll it
 * back.
 */
public final class CheckoutOrchestrator {
    public final Settings settings;
    public final Services services;
    private final DecisionClient decisions;
    private final MandateVerifier mandates;
    private final Map<String, Order> byKey = new HashMap<>(); // idempotency: one order per key

    private final Step checkout = new S1Checkout();
    private final Step fraud = new S2Fraud();
    private final Step taxAddress = new S3TaxAddress();
    private final Step charge = new S4Charge();
    private final Step entitlements = new S5Entitlements();
    private final Step fulfillment = new S6Fulfillment();
    private final List<Step> afterConfirmation = List.of(new S7Email(), new S8Recommendations());

    public CheckoutOrchestrator(Settings settings) {
        this(settings, new Services(), defaultClient(settings));
    }

    public CheckoutOrchestrator(Settings settings, Services services, DecisionClient decisions) {
        this.settings = settings;
        this.services = services;
        this.decisions = decisions;
        this.mandates = new MandateVerifier(settings.merchantId(), settings.ap2DevKey());
    }

    private static DecisionClient defaultClient(Settings settings) {
        if (settings.version() != Version.B) {
            return null;
        }
        return settings.decisionBackend().equals("jev") ? new JevDecisionClient() : new StubDecisionClient();
    }

    public Order run(CheckoutRequest request) {
        String key = request.idempotencyKey();
        if (key != null && byKey.containsKey(key)) {
            return byKey.get(key); // replayed request: same order, no second charge
        }
        if (settings.version() == Version.C) {
            return new FullAgentCheckout().run(request);
        }

        StepContext ctx = new StepContext(settings, services, mandates, decisions);
        Order order = new Order(request);
        if (key != null) {
            byKey.put(key, order);
        }

        criticalPath(order, ctx);
        if (order.status == OrderStatus.CONFIRMED) {
            for (Step step : afterConfirmation) {
                try {
                    execute(step, order, ctx);
                } catch (RuntimeException alreadyRecorded) {
                    // the order stands
                }
            }
        }
        return order;
    }

    private void criticalPath(Order order, StepContext ctx) {
        try {
            execute(checkout, order, ctx);
            execute(fraud, order, ctx);
        } catch (StepFailed err) {
            end(order, OrderStatus.DECLINED, err.getMessage());
            return;
        }
        if (order.fraudVerdict == FraudVerdict.DECLINE) {
            end(order, OrderStatus.DECLINED, "declined by fraud check");
            return;
        }
        if (order.fraudVerdict == FraudVerdict.REVIEW) {
            // TODO: human review queue with a wait-for-callback, then resume at step 3.
            end(order, OrderStatus.IN_REVIEW, "held for human review");
            return;
        }

        try {
            execute(taxAddress, order, ctx);
            execute(charge, order, ctx);
        } catch (StepFailed err) {
            end(order, OrderStatus.FAILED, err.getMessage()); // no money moved
            return;
        }

        try {
            execute(entitlements, order, ctx);
        } catch (StepFailed err) {
            services.payments.refund(order.chargeId);
            end(order, OrderStatus.REFUNDED, err.getMessage());
            return;
        }

        try {
            execute(fulfillment, order, ctx);
        } catch (StepFailed err) {
            services.entitlements.revoke(order.id);
            order.entitlements = List.of();
            services.payments.refund(order.chargeId);
            end(order, OrderStatus.REFUNDED, err.getMessage());
            return;
        }

        order.status = OrderStatus.CONFIRMED;
    }

    private static void end(Order order, OrderStatus status, String reason) {
        order.status = status;
        order.failure = reason;
    }

    private static void execute(Step step, Order order, StepContext ctx) {
        long started = System.nanoTime();
        try {
            String note = step.run(order, ctx);
            ctx.record(order, step.name(), "ok", note, started);
        } catch (StepFailed err) {
            ctx.record(order, step.name(), "failed", err.getMessage(), started);
            throw err;
        } catch (RuntimeException err) {
            ctx.record(order, step.name(), "skipped", err.toString(), started);
            throw err;
        }
    }
}
