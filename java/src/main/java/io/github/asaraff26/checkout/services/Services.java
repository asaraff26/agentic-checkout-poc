package io.github.asaraff26.checkout.services;

import io.github.asaraff26.checkout.domain.Address;
import io.github.asaraff26.checkout.domain.CartLine;
import io.github.asaraff26.checkout.domain.Order;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * In-memory stand-ins for the systems the checkout talks to. Test data only, no real money.
 *
 * <p>Each nested class is the seam where a real integration goes later (payment processor, tax
 * engine, inventory, entitlements, email, recommender). Split them into their own files, behind
 * interfaces, as each one becomes real.
 */
public final class Services {
    public final PaymentGateway payments = new PaymentGateway();
    public final TaxEngine tax = new TaxEngine();
    public final Inventory inventory = new Inventory();
    public final Entitlements entitlements = new Entitlements();
    public final EmailSender email = new EmailSender();
    public final Recommender recommender = new Recommender();

    public static final class PaymentException extends RuntimeException {
        public PaymentException(String message) {
            super(message);
        }
    }

    public static final class StockOutException extends RuntimeException {
        public StockOutException(String sku) {
            super(sku);
        }
    }

    /** Charges exactly once per idempotency key. A token starting with tok_fail is declined. */
    public static final class PaymentGateway {
        public final Map<String, Long> charges = new HashMap<>();
        public final Set<String> refunded = new HashSet<>();
        private final Map<String, String> byKey = new HashMap<>();

        public String charge(String token, long amountCents, String idempotencyKey) {
            if (byKey.containsKey(idempotencyKey)) {
                return byKey.get(idempotencyKey);
            }
            if (token.startsWith("tok_fail")) {
                throw new PaymentException("card_declined");
            }
            String chargeId = "ch_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            charges.put(chargeId, amountCents);
            byKey.put(idempotencyKey, chargeId);
            return chargeId;
        }

        public void refund(String chargeId) {
            refunded.add(chargeId);
        }
    }

    public static final class TaxEngine {
        // Rates in basis points (625 = 6.25%), so the math stays in whole numbers.
        private static final Map<String, Long> RATES_BP = Map.of("CA", 725L, "IL", 625L, "NY", 400L, "TX", 625L);
        private static final long DEFAULT_BP = 500;

        /** Rounded down to the cent (D-025). Integer math: a double product can floor one cent low. */
        public long taxCents(long subtotalCents, Address shipTo) {
            return Math.floorDiv(subtotalCents * RATES_BP.getOrDefault(shipTo.region(), DEFAULT_BP), 10_000L);
        }
    }

    public static final class Inventory {
        public final Map<String, Integer> stock = new HashMap<>();
        private static final int DEFAULT_STOCK = 1_000;

        public int available(String sku) {
            return stock.getOrDefault(sku, DEFAULT_STOCK);
        }

        /** All or nothing. */
        public void reserve(List<CartLine> lines) {
            for (CartLine line : lines) {
                if (available(line.sku()) < line.quantity()) {
                    throw new StockOutException(line.sku());
                }
            }
            for (CartLine line : lines) {
                stock.put(line.sku(), available(line.sku()) - line.quantity());
            }
        }
    }

    public static final class Entitlements {
        public final Map<String, List<String>> granted = new HashMap<>();

        public List<String> grant(Order order) {
            List<String> items = order.request.lines().stream()
                    .filter(line -> line.tags().contains("subscription"))
                    .map(line -> "ent:" + line.sku())
                    .toList();
            granted.put(order.id, items);
            return items;
        }

        public void revoke(String orderId) {
            granted.remove(orderId);
        }
    }

    public static final class EmailSender {
        public record Sent(String to, String variant, String orderId) {
        }

        public final List<Sent> sent = new ArrayList<>();

        public void send(String to, String variant, String orderId) {
            sent.add(new Sent(to, variant, orderId));
        }
    }

    /** The "existing recommender": a fixed shortlist minus what was just bought. */
    public static final class Recommender {
        public List<String> shortlist(Order order) {
            Set<String> bought = new HashSet<>();
            order.request.lines().forEach(line -> bought.add(line.sku()));
            return Catalog.ITEMS.keySet().stream().filter(sku -> !bought.contains(sku)).toList();
        }
    }
}
