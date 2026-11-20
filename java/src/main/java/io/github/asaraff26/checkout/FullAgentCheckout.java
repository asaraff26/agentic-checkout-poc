package io.github.asaraff26.checkout;

import io.github.asaraff26.checkout.domain.CheckoutRequest;
import io.github.asaraff26.checkout.domain.Order;

/**
 * Version C: a full LLM agent drives the checkout, calling each step as a tool.
 *
 * <p>Placeholder. It exists as a contrast case, to measure what "fully agentic" costs on a workflow
 * that is mostly rules (design estimate: ~30,000 input and ~1,500 output tokens per order).
 *
 * <p>Plan:
 * <ol>
 *   <li>Expose the eight {@code Step} classes as tools (name, description, JSON schema).</li>
 *   <li>Run an agent loop: the model picks the next tool until the order is confirmed or failed.</li>
 *   <li>Keep the same guard rails as code: charge idempotency, mandate checks, compensation.</li>
 *   <li>Record tokens per turn into {@code Order.trace} so the scorecard compares A / B / C like for like.</li>
 * </ol>
 */
public final class FullAgentCheckout {

    public Order run(CheckoutRequest request) {
        throw new UnsupportedOperationException("Version C (full agent) is not implemented yet. See FullAgentCheckout.");
    }
}
