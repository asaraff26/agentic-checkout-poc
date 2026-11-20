package io.github.asaraff26.checkout.steps;

import io.github.asaraff26.checkout.domain.Order;

/**
 * Step 5: grant entitlements and set up the subscription. Code only.
 *
 * <p>Must be exact and reversible. If it cannot complete, the orchestrator refunds step 4.
 */
public final class S5Entitlements implements Step {

    @Override
    public String name() {
        return "5_entitlements";
    }

    @Override
    public String run(Order order, StepContext ctx) {
        try {
            order.entitlements = ctx.services.entitlements.grant(order);
        } catch (RuntimeException err) {
            throw new StepFailed("entitlements failed: " + err.getMessage());
        }
        return "granted " + order.entitlements.size();
    }
}
