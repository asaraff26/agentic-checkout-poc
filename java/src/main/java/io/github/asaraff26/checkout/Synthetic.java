package io.github.asaraff26.checkout;

import io.github.asaraff26.checkout.domain.Address;
import io.github.asaraff26.checkout.domain.CartLine;
import io.github.asaraff26.checkout.domain.Channel;
import io.github.asaraff26.checkout.domain.CheckoutRequest;
import io.github.asaraff26.checkout.domain.Customer;
import io.github.asaraff26.checkout.domain.Mandate;
import io.github.asaraff26.checkout.domain.PaymentMethod;
import io.github.asaraff26.checkout.frontdoor.MandateVerifier;
import io.github.asaraff26.checkout.services.Catalog;
import io.github.asaraff26.checkout.services.Services;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Synthetic orders with labeled fraud cases. No real customer data, ever.
 *
 * <p>Fraud labels are correlated with the risk signals but noisy on purpose, so neither the rules
 * nor a model can score 100%.
 * TODO: richer signals (device, velocity, history) and a held-out labeled set.
 */
public final class Synthetic {

    public record Labeled(CheckoutRequest request, boolean fraud) {
    }

    private static final String[][] REGIONS = {
            {"Naperville", "IL", "60540"}, {"San Jose", "CA", "95112"}, {"Austin", "TX", "73301"}, {"Albany", "NY", "12207"}};
    private static final String[] RISKY_COUNTRIES = {"RO", "NG", "BR"};

    private Synthetic() {
    }

    public static List<Labeled> makeOrders(int n, Settings settings, long seed) {
        return makeOrders(n, settings, seed, 0.3, 0.08);
    }

    public static List<Labeled> makeOrders(int n, Settings settings, long seed, double agentShare, double fraudRate) {
        Random rng = new Random(seed);
        Services.TaxEngine tax = new Services.TaxEngine();
        List<Labeled> orders = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            boolean fraud = rng.nextDouble() < fraudRate;
            String[] region = REGIONS[rng.nextInt(REGIONS.length)];
            Address address = new Address((1 + rng.nextInt(999)) + " Main St", region[0], region[1], region[2], "US");

            List<String> skus = new ArrayList<>(Catalog.ITEMS.keySet());
            Collections.shuffle(skus, rng);
            List<CartLine> lines = skus.subList(0, 1 + rng.nextInt(3)).stream()
                    .map(sku -> Catalog.get(sku).withQuantity(1 + rng.nextInt(2)))
                    .toList();

            boolean risky = fraud ? rng.nextDouble() < 0.8 : rng.nextDouble() < 0.03;
            Customer customer = new Customer("cus_" + i, "user" + i + "@example.com", "User " + i, "user" + i,
                    risky ? 0 : rng.nextInt(13), risky ? rng.nextInt(6) : 10 + rng.nextInt(890));
            Map<String, Object> signals = Map.of(
                    "ip_country", risky ? RISKY_COUNTRIES[rng.nextInt(RISKY_COUNTRIES.length)] : "US",
                    "attempts_last_hour", risky && rng.nextDouble() < 0.6 ? 3 + rng.nextInt(4) : rng.nextInt(2));

            Channel channel = rng.nextDouble() < agentShare ? Channel.AGENT : Channel.HUMAN;
            Mandate mandate = null;
            if (channel == Channel.AGENT) {
                long subtotal = lines.stream().mapToLong(CartLine::totalCents).sum();
                long total = subtotal + tax.taxCents(subtotal, address);
                boolean humanPresent = rng.nextDouble() < 0.7;
                mandate = MandateVerifier.sign(new Mandate(humanPresent ? "cart" : "intent", settings.merchantId(),
                        humanPresent ? total : total + 5_000, settings.currency(),
                        Instant.now().plus(Duration.ofHours(1)), humanPresent, ""), settings.ap2DevKey());
            }
            orders.add(new Labeled(new CheckoutRequest(lines, customer, new PaymentMethod("tok_test_" + i, "4242"),
                    address, address, channel, signals, mandate, "sim-" + seed + "-" + i), fraud));
        }
        return orders;
    }
}
