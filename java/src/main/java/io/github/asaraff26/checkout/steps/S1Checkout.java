package io.github.asaraff26.checkout.steps;

import io.github.asaraff26.checkout.domain.Channel;
import io.github.asaraff26.checkout.domain.Order;

/**
 * Step 1: turn the cart into an order draft. Code only.
 *
 * <p>The front door is decided by channel, not guessed: an order on the agent channel must carry a
 * mandate (it is verified in step 2).
 */
public final class S1Checkout implements Step {

    @Override
    public String name() {
        return "1_checkout";
    }

    @Override
    public String run(Order order, StepContext ctx) {
        var request = order.request;
        if (request.lines().isEmpty()) {
            throw new StepFailed("cart is empty");
        }
        if (request.lines().stream().anyMatch(line -> line.quantity() < 1 || line.unitPriceCents() < 0)) {
            throw new StepFailed("invalid cart line");
        }
        if (request.channel() == Channel.AGENT && request.mandate() == null) {
            throw new StepFailed("agent checkout requires an AP2 mandate");
        }
        return "front door: " + request.channel().name().toLowerCase();
    }
}
