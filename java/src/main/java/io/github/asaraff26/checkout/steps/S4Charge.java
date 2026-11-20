package io.github.asaraff26.checkout.steps;

import io.github.asaraff26.checkout.domain.Channel;
import io.github.asaraff26.checkout.domain.Order;
import io.github.asaraff26.checkout.services.Services.PaymentException;

/**
 * Step 4: charge the card. Code only. Money moves exactly once.
 *
 * <p>The charge is keyed on the order, so a retry or a replayed request cannot charge twice. For
 * agent orders the final total (with tax) is re-checked against the mandate limit.
 * TODO (AP2): attach the Payment Mandate so the network and issuer know an agent was involved.
 */
public final class S4Charge implements Step {

    @Override
    public String name() {
        return "4_charge";
    }

    @Override
    public String run(Order order, StepContext ctx) {
        var request = order.request;
        if (request.channel() == Channel.AGENT && order.totalCents > request.mandate().maxAmountCents()) {
            throw new StepFailed("total with tax exceeds mandate limit");
        }
        String key = "charge:" + order.id;
        String lastError = "";
        for (int attempt = 0; attempt < 2; attempt++) { // retry once, then fail the order (nothing to undo yet)
            try {
                order.chargeId = ctx.services.payments.charge(request.paymentMethod().token(), order.totalCents, key);
                return "charged " + order.totalCents;
            } catch (PaymentException err) {
                lastError = err.getMessage();
            }
        }
        throw new StepFailed("payment failed: " + lastError);
    }
}
