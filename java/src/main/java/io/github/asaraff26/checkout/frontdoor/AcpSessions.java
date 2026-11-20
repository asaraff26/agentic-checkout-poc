package io.github.asaraff26.checkout.frontdoor;

import io.github.asaraff26.checkout.CheckoutOrchestrator;
import io.github.asaraff26.checkout.domain.Address;
import io.github.asaraff26.checkout.domain.CartLine;
import io.github.asaraff26.checkout.domain.Channel;
import io.github.asaraff26.checkout.domain.CheckoutRequest;
import io.github.asaraff26.checkout.domain.Customer;
import io.github.asaraff26.checkout.domain.Mandate;
import io.github.asaraff26.checkout.domain.Order;
import io.github.asaraff26.checkout.domain.OrderStatus;
import io.github.asaraff26.checkout.domain.PaymentMethod;
import io.github.asaraff26.checkout.services.Catalog;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Front door A: an AI shopping agent checks out through ACP-style checkout sessions.
 *
 * <p>Simplified ACP shape: create, update, retrieve, complete, cancel. Every call returns the full,
 * authoritative cart (tax and totals computed here), so the agent never calculates prices.
 * {@code complete} carries the delegated payment token and the AP2 mandate, then hands over to the
 * same orchestrator the human door uses.
 *
 * <p>Framework-free on purpose, so it can sit behind HTTP or MCP. TODO: expose as
 * {@code /checkout_sessions} endpoints; align fields with the ACP spec snapshot you target; add
 * request signing, webhook events, and the delegated-payment token limits check.
 */
public final class AcpSessions {

    /** sku to quantity; insertion order is kept. */
    public static final class Session {
        public final String id = "cs_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        public String status = "not_ready_for_payment";
        public Map<String, Integer> items = new LinkedHashMap<>();
        public Customer buyer;
        public Address fulfillmentAddress;
        public Order order;
    }

    private final CheckoutOrchestrator orchestrator;
    private final Map<String, Session> sessions = new HashMap<>();

    public AcpSessions(CheckoutOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    /** Any argument may be null. */
    public Session create(Map<String, Integer> items, Customer buyer, Address fulfillmentAddress) {
        Session session = new Session();
        sessions.put(session.id, session);
        return update(session.id, items, buyer, fulfillmentAddress);
    }

    public Session get(String sessionId) {
        Session session = sessions.get(sessionId);
        if (session == null) {
            throw new NoSuchElementException("session not found: " + sessionId);
        }
        return session;
    }

    /** Null arguments leave that part of the session unchanged. */
    public Session update(String sessionId, Map<String, Integer> items, Customer buyer, Address fulfillmentAddress) {
        Session session = get(sessionId);
        if (session.status.equals("completed") || session.status.equals("canceled")) {
            throw new IllegalStateException("session is " + session.status);
        }
        if (items != null) {
            for (String sku : items.keySet()) {
                if (Catalog.get(sku) == null) {
                    throw new IllegalArgumentException("unknown sku: " + sku);
                }
            }
            session.items = new LinkedHashMap<>(items);
        }
        if (buyer != null) {
            session.buyer = buyer;
        }
        if (fulfillmentAddress != null) {
            session.fulfillmentAddress = fulfillmentAddress;
        }
        boolean ready = !session.items.isEmpty() && session.buyer != null && session.fulfillmentAddress != null;
        session.status = ready ? "ready_for_payment" : "not_ready_for_payment";
        return session;
    }

    public Session cancel(String sessionId) {
        Session session = get(sessionId);
        if (session.status.equals("completed")) {
            throw new IllegalStateException("session is completed");
        }
        session.status = "canceled";
        return session;
    }

    /**
     * @param paymentToken delegated, spend-limited token; the merchant never sees the card
     * @param mandate      AP2 proof of what the human approved
     */
    public Session complete(String sessionId, String paymentToken, Mandate mandate, Map<String, Object> signals,
                            String idempotencyKey) {
        Session session = get(sessionId);
        if (session.status.equals("completed")) {
            return session; // replay: same order, no second charge
        }
        if (!session.status.equals("ready_for_payment")) {
            throw new IllegalStateException("session is " + session.status);
        }
        CheckoutRequest request = new CheckoutRequest(lines(session), session.buyer,
                new PaymentMethod(paymentToken, "0000"), session.fulfillmentAddress, session.fulfillmentAddress,
                Channel.AGENT, signals == null ? Map.of() : signals, mandate,
                idempotencyKey != null ? idempotencyKey : "acp:" + session.id);
        session.order = orchestrator.run(request);
        if (session.order.status == OrderStatus.CONFIRMED) {
            session.status = "completed";
        }
        return session;
    }

    /** The authoritative cart, as the merchant computes it. */
    public Map<String, Object> view(Session session) {
        List<CartLine> lines = lines(session);
        long subtotal = lines.stream().mapToLong(CartLine::totalCents).sum();
        long tax = session.fulfillmentAddress == null ? 0
                : orchestrator.services.tax.taxCents(subtotal, session.fulfillmentAddress);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", session.id);
        view.put("status", session.status);
        view.put("currency", orchestrator.settings.currency());
        view.put("line_items", lines);
        view.put("totals", Map.of("subtotal_cents", subtotal, "tax_cents", tax, "total_cents", subtotal + tax));
        if (session.order != null) {
            Map<String, Object> order = new LinkedHashMap<>();
            order.put("id", session.order.id);
            order.put("status", session.order.status.name().toLowerCase());
            order.put("message", session.order.failure);
            // No page for an agent to look at: recommendations go back as data.
            order.put("recommendations", session.order.recommendations);
            view.put("order", order);
        }
        return view;
    }

    private static List<CartLine> lines(Session session) {
        return session.items.entrySet().stream()
                .map(item -> Catalog.get(item.getKey()).withQuantity(item.getValue()))
                .toList();
    }
}
