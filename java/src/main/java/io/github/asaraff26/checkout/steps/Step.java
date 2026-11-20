package io.github.asaraff26.checkout.steps;

import io.github.asaraff26.checkout.domain.Order;

/** One of the eight checkout steps. */
public interface Step {

    String name();

    /**
     * Do the step's work on the order.
     *
     * @return a short note for the audit trail
     * @throws StepFailed when the step cannot complete; the orchestrator decides what to undo
     */
    String run(Order order, StepContext ctx);
}
