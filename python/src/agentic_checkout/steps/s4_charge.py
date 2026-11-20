"""Step 4: charge the card. Code only. Money moves exactly once.

The charge is keyed on the order, so a retry or a replayed request cannot charge twice.
For agent orders the final total (with tax) is re-checked against the mandate limit.
TODO (AP2): attach the Payment Mandate so the network and issuer know an agent was involved.
"""
from __future__ import annotations

from ..domain import Channel, Order
from ..services import PaymentError
from .base import StepContext, StepFailed

NAME = "4_charge"


def run(order: Order, ctx: StepContext) -> str:
    request = order.request
    if request.channel is Channel.AGENT and order.total_cents > request.mandate.max_amount_cents:
        raise StepFailed("total with tax exceeds mandate limit")
    key = f"charge:{order.id}"
    last_error = ""
    for _ in range(2):  # retry once, then fail the order (nothing to undo yet)
        try:
            order.charge_id = ctx.services.payments.charge(request.payment_method.token, order.total_cents, key)
            return f"charged {order.total_cents}"
        except PaymentError as err:
            last_error = str(err)
    raise StepFailed(f"payment failed: {last_error}")
