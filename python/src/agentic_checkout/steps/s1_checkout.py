"""Step 1: turn the cart into an order draft. Code only.

The front door is decided by channel, not guessed: an order on the agent channel
must carry a mandate (it is verified in step 2).
"""
from __future__ import annotations

from ..domain import Channel, CheckoutRequest, Order
from .base import StepContext, StepFailed

NAME = "1_checkout"


def build(request: CheckoutRequest) -> Order:
    order = Order(request=request)
    order.subtotal_cents = sum(line.unit_price_cents * line.quantity for line in request.lines)
    return order


def run(order: Order, ctx: StepContext) -> str:
    request = order.request
    if not request.lines:
        raise StepFailed("cart is empty")
    if any(line.quantity < 1 or line.unit_price_cents < 0 for line in request.lines):
        raise StepFailed("invalid cart line")
    if request.channel is Channel.AGENT and request.mandate is None:
        raise StepFailed("agent checkout requires an AP2 mandate")
    return f"front door: {request.channel.value}"
