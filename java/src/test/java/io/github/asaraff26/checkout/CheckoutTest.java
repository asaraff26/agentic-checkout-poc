package io.github.asaraff26.checkout;

import io.github.asaraff26.checkout.decisions.DecisionClient;
import io.github.asaraff26.checkout.decisions.DecisionResult;
import io.github.asaraff26.checkout.decisions.Question;
import io.github.asaraff26.checkout.domain.Address;
import io.github.asaraff26.checkout.domain.CheckoutRequest;
import io.github.asaraff26.checkout.domain.Customer;
import io.github.asaraff26.checkout.domain.Mandate;
import io.github.asaraff26.checkout.domain.Order;
import io.github.asaraff26.checkout.domain.OrderStatus;
import io.github.asaraff26.checkout.domain.PaymentMethod;
import io.github.asaraff26.checkout.domain.StepRecord;
import io.github.asaraff26.checkout.domain.Version;
import io.github.asaraff26.checkout.frontdoor.AcpSessions;
import io.github.asaraff26.checkout.frontdoor.HumanFrontDoor;
import io.github.asaraff26.checkout.frontdoor.MandateVerifier;
import io.github.asaraff26.checkout.services.Catalog;
import io.github.asaraff26.checkout.services.Services;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckoutTest {
    private static final Address HOME = new Address("1 Main St", "Naperville", "IL", "60540", "US");
    private static final Customer BUYER = new Customer("cus_1", "a@example.com", "Priya Raman", "praman", 3, 400);
    private static final Settings A = Settings.defaults().withVersion(Version.A);
    private static final Settings B = Settings.defaults().withVersion(Version.B);

    private static CheckoutRequest request() {
        return CheckoutRequest.human(List.of(Catalog.get("SKU-TEE"), Catalog.get("SKU-PLAN")), BUYER,
                new PaymentMethod("tok_test_1", "4242"), HOME);
    }

    private static Mandate mandate(Settings settings, long amount, Duration validFor) {
        return MandateVerifier.sign(new Mandate("cart", settings.merchantId(), amount, "USD",
                Instant.now().plus(validFor), true, ""), settings.ap2DevKey());
    }

    @Test
    void versionARunsAllEightStepsWithoutAi() {
        Order order = new CheckoutOrchestrator(A).run(request());
        assertEquals(OrderStatus.CONFIRMED, order.status);
        assertEquals("12345678", order.trace.stream().map(r -> r.step().substring(0, 1)).collect(Collectors.joining()));
        assertEquals(order.subtotalCents + order.taxCents, order.totalCents);
        assertEquals(List.of("ent:SKU-PLAN"), order.entitlements);
        assertEquals(0, order.tokensIn());
        assertFalse(order.trace.stream().anyMatch(StepRecord::aiUsed));
    }

    @Test
    void versionBUsesAiOnlyAtDecisionSteps() {
        Order order = new CheckoutOrchestrator(B).run(request());
        assertEquals(OrderStatus.CONFIRMED, order.status);
        Set<String> aiSteps = order.trace.stream().filter(StepRecord::aiUsed).map(StepRecord::step).collect(Collectors.toSet());
        assertEquals(Set.of("2_eligibility_fraud", "7_email", "8_recommendations"), aiSteps);
        assertTrue(order.tokensIn() > 0);
        assertEquals("subscription", order.emailVariant);
    }

    @Test
    void aiFailureFallsBackToRules() {
        DecisionClient broken = new DecisionClient() {
            @Override
            public String name() {
                return "broken";
            }

            @Override
            public DecisionResult ask(String state, Map<String, Question> questions, Map<String, Object> facts) {
                throw new IllegalStateException("timeout");
            }
        };
        Order order = new CheckoutOrchestrator(B, new Services(), broken).run(request());
        assertEquals(OrderStatus.CONFIRMED, order.status);
        assertTrue(order.trace.stream().filter(StepRecord::aiUsed).allMatch(StepRecord::aiFallback));
    }

    @Test
    void riskyOrderIsStoppedBeforeAnyCharge() {
        CheckoutOrchestrator orchestrator = new CheckoutOrchestrator(A);
        Order order = orchestrator.run(request().withSignals(Map.of("ip_country", "RO", "attempts_last_hour", 5)));
        assertEquals(OrderStatus.DECLINED, order.status);
        assertTrue(orchestrator.services.payments.charges.isEmpty());
    }

    @Test
    void stockOutRefundsAndRevokes() {
        CheckoutOrchestrator orchestrator = new CheckoutOrchestrator(A);
        orchestrator.services.inventory.stock.put("SKU-TEE", 0);
        Order order = orchestrator.run(request());
        assertEquals(OrderStatus.REFUNDED, order.status);
        assertTrue(orchestrator.services.payments.refunded.contains(order.chargeId));
        assertTrue(order.entitlements.isEmpty());
        assertFalse(orchestrator.services.entitlements.granted.containsKey(order.id));
    }

    @Test
    void replayedRequestChargesOnce() {
        CheckoutOrchestrator orchestrator = new CheckoutOrchestrator(A);
        Order first = orchestrator.run(request().withIdempotencyKey("k1"));
        Order second = orchestrator.run(request().withIdempotencyKey("k1"));
        assertEquals(first.id, second.id);
        assertEquals(1, orchestrator.services.payments.charges.size());
    }

    @Test
    void agentOrderNeedsAValidMandate() {
        CheckoutOrchestrator orchestrator = new CheckoutOrchestrator(A);
        Duration hour = Duration.ofHours(1);
        assertEquals(OrderStatus.CONFIRMED, orchestrator.run(request().viaAgent(mandate(A, 100_000, hour))).status);

        List<Mandate> bad = List.of(
                mandate(A, 100_000, Duration.ofMinutes(-1)),          // expired
                mandate(A, 100, hour).withMaxAmountCents(100_000),    // tampered after signing
                mandate(A, 100, hour));                               // over the limit
        for (Mandate mandate : bad) {
            Order order = orchestrator.run(request().viaAgent(mandate));
            assertEquals(OrderStatus.DECLINED, order.status, order.failure);
        }
        assertEquals(OrderStatus.DECLINED, orchestrator.run(request().viaAgent(null)).status);
        assertEquals(1, orchestrator.services.payments.charges.size());
    }

    @Test
    void humanFrontDoorReturnsAConfirmationPage() {
        var response = new HumanFrontDoor(new CheckoutOrchestrator(B)).checkout(request().lines(), BUYER,
                new PaymentMethod("tok_test_1", "4242"), HOME, HOME, Map.of(), "h1");
        assertEquals("confirmed", response.get("status"));
        assertFalse(((List<?>) ((Map<?, ?>) response.get("confirmation_page")).get("recommendations")).isEmpty());
    }

    @Test
    void agentFrontDoorSessionFlow() {
        CheckoutOrchestrator orchestrator = new CheckoutOrchestrator(B);
        AcpSessions sessions = new AcpSessions(orchestrator);
        AcpSessions.Session session = sessions.create(Map.of("SKU-MUG", 2), null, null);
        assertEquals("not_ready_for_payment", session.status);

        sessions.update(session.id, null, BUYER, HOME);
        assertEquals("ready_for_payment", session.status);
        long total = (Long) ((Map<?, ?>) sessions.view(session).get("totals")).get("total_cents");
        assertEquals(3_600 + Math.round(3_600 * 0.0625), total); // merchant-computed, authoritative

        Mandate mandate = mandate(B, total, Duration.ofHours(1));
        sessions.complete(session.id, "tok_delegated_1", mandate, null, null);
        assertEquals("completed", session.status);
        assertEquals(OrderStatus.CONFIRMED, session.order.status);
        assertFalse(session.order.recommendations.isEmpty());

        String orderId = session.order.id;
        sessions.complete(session.id, "tok_delegated_1", mandate, null, null); // replay
        assertEquals(orderId, session.order.id);
        assertEquals(1, orchestrator.services.payments.charges.size());
        assertThrows(IllegalStateException.class, () -> sessions.cancel(session.id));
    }

    @Test
    void versionCIsAClearPlaceholder() {
        CheckoutOrchestrator orchestrator = new CheckoutOrchestrator(Settings.defaults().withVersion(Version.C));
        assertThrows(UnsupportedOperationException.class, () -> orchestrator.run(request()));
    }

    @Test
    void simulationScorecard() {
        Simulation.Scorecard a = Simulation.run(200, Version.A, 7, Settings.defaults());
        Simulation.Scorecard b = Simulation.run(200, Version.B, 7, Settings.defaults());
        assertEquals(0.0, a.tokensInPerOrder());
        assertTrue(b.tokensInPerOrder() > 0 && b.costPerOrder() > 0);
        assertTrue(b.agentShare() > 0 && b.agentShare() < 1);
        assertTrue(b.fraudRecall() > 0.5);
    }

    @Test
    void taxRoundsDownToTheCent() {
        // D-025: tax is rounded down. B-FR-02's TX order is an exact half cent ($83.625).
        var tax = new Services.TaxEngine();
        var austin = new Address("455 Oak Ave Apt 3B", "Austin", "TX", "78701", "US");
        assertEquals(8_362, tax.taxCents(133_800, austin)); // $83.625 -> $83.62
        assertEquals(281, tax.taxCents(4_499, HOME));        // LEG-HP-01: $2.811875 -> $2.81
        assertEquals(156, tax.taxCents(2_500, HOME));        // B-FR-01: $1.5625 -> $1.56
    }
}
