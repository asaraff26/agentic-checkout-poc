package io.github.asaraff26.checkout.steps;

import io.github.asaraff26.checkout.decisions.Kind;
import io.github.asaraff26.checkout.decisions.Question;
import io.github.asaraff26.checkout.domain.Order;

import java.util.Map;

/**
 * Step 3: tax and address verification. Code, with AI only for the ambiguous address.
 *
 * <p>Tax is always the tax engine. The address check is a rule; only the ambiguous case (same
 * country, different postal code) goes to an AI decision task in version B.
 */
public final class S3TaxAddress implements Step {

    static final Map<String, Question> QUESTIONS = Map.of("address_plausible", new Question(Kind.NOUL,
            "Do the billing and shipping addresses plausibly belong to the same cardholder?", Map.of(
            "true", "A normal reason fits, such as work vs. home or a gift nearby.",
            "false", "The addresses look unrelated to each other.")));

    @Override
    public String name() {
        return "3_tax_address";
    }

    @Override
    public String run(Order order, StepContext ctx) {
        var request = order.request;
        order.taxCents = ctx.services.tax.taxCents(order.subtotalCents, request.shippingAddress());
        order.totalCents = order.subtotalCents + order.taxCents;

        String match = addressMatch(order);
        if (match.equals("mismatch")) {
            throw new StepFailed("billing and shipping country differ; ask customer to correct the address");
        }
        if (match.equals("ambiguous")) {
            int orderCount = request.customer().orderCount();
            String state = "Billing: " + request.billingAddress() + ". Shipping: " + request.shippingAddress()
                    + ". Customer has " + orderCount + " earlier orders.";
            boolean plausible = ctx.ask(state, QUESTIONS, Map.of("order_count", orderCount))
                    .map(result -> result.answers().get("address_plausible").asBoolean())
                    .orElse(orderCount > 0);
            if (!plausible) {
                throw new StepFailed("address needs confirmation; ask customer to confirm");
            }
        }
        return "tax=" + order.taxCents + " address=" + match;
    }

    static String addressMatch(Order order) {
        var bill = order.request.billingAddress();
        var ship = order.request.shippingAddress();
        if (!bill.country().equals(ship.country())) {
            return "mismatch";
        }
        return bill.postalCode().equals(ship.postalCode()) ? "match" : "ambiguous";
    }
}
