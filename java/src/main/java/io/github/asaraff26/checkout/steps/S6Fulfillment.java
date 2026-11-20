package io.github.asaraff26.checkout.steps;

import io.github.asaraff26.checkout.decisions.Kind;
import io.github.asaraff26.checkout.decisions.Question;
import io.github.asaraff26.checkout.domain.Order;
import io.github.asaraff26.checkout.services.Services.StockOutException;

import java.util.List;
import java.util.Map;

/**
 * Step 6: warehouse routing and inventory update. Hybrid for routing, code for inventory.
 *
 * <p>Default routing is a rule. In version B, orders that look like exceptions are classified by
 * an AI decision task. The stock decrement is always code.
 * TODO: run routing and the inventory update in parallel, and handle split / backorder.
 */
public final class S6Fulfillment implements Step {

    static final Map<String, Question> QUESTIONS = Map.of("routing_class", new Question(Kind.CHOICE,
            "How should this order be routed?", Map.of(
            "standard", "Ship from the default warehouse.",
            "split", "Ship from more than one warehouse.",
            "backorder", "Some items must wait for stock.",
            "special_handling", "Fragile or hazardous items need a special facility.")));

    static final Map<String, String> WAREHOUSES = Map.of("standard", "WH-CENTRAL", "split", "WH-CENTRAL+WH-WEST",
            "backorder", "WH-CENTRAL", "special_handling", "WH-SPECIAL");

    @Override
    public String name() {
        return "6_routing_inventory";
    }

    @Override
    public String run(Order order, StepContext ctx) {
        List<String> tags = order.request.lines().stream().flatMap(line -> line.tags().stream()).distinct().sorted().toList();
        boolean isException = tags.contains("fragile") || tags.contains("hazmat");

        String routing = isException ? "special_handling" : "standard"; // the default rules
        if (isException) {
            routing = ctx.ask("Order lines: " + order.request.lines(), QUESTIONS, Map.of("tags", tags))
                    .map(result -> result.answers().get("routing_class").asString())
                    .orElse(routing);
        }
        order.routingClass = routing;
        order.warehouse = WAREHOUSES.getOrDefault(routing, "WH-CENTRAL");

        try {
            ctx.services.inventory.reserve(order.request.lines());
        } catch (StockOutException err) {
            throw new StepFailed("stock-out on " + err.getMessage());
        }
        return routing + " via " + order.warehouse;
    }
}
