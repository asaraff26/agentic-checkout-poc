"""Step 3: tax and address verification. Code, with AI only for the ambiguous address.

Tax is always the tax engine. The address check is a rule; only the ambiguous case
(same region, different postal code) goes to an AI decision task in version B.
"""
from __future__ import annotations

from ..decisions import Kind, Question
from ..domain import Order
from .base import StepContext, StepFailed

NAME = "3_tax_address"

QUESTIONS = {
    "address_plausible": Question(
        Kind.NOUL,
        "Do the billing and shipping addresses plausibly belong to the same cardholder?",
        {"true": "A normal reason fits, such as work vs. home or a gift nearby.",
         "false": "The addresses look unrelated to each other."},
    )
}


def address_match(order: Order) -> str:
    bill, ship = order.request.billing_address, order.request.shipping_address
    if bill.country != ship.country:
        return "mismatch"
    if bill.postal_code == ship.postal_code:
        return "match"
    return "ambiguous"


def run(order: Order, ctx: StepContext) -> str:
    request = order.request
    order.tax_cents = ctx.services.tax.tax_cents(order.subtotal_cents, request.shipping_address)
    order.total_cents = order.subtotal_cents + order.tax_cents

    match = address_match(order)
    if match == "mismatch":
        raise StepFailed("billing and shipping country differ; ask customer to correct the address")
    if match == "ambiguous":
        facts = {"order_count": request.customer.order_count}
        state = (
            f"Billing: {request.billing_address.model_dump()}. "
            f"Shipping: {request.shipping_address.model_dump()}. "
            f"Customer has {request.customer.order_count} earlier orders."
        )
        result = ctx.ask(state, QUESTIONS, facts)
        plausible = result.answers["address_plausible"].value if result else request.customer.order_count > 0
        if not plausible:
            raise StepFailed("address needs confirmation; ask customer to confirm")
    return f"tax={order.tax_cents} address={match}"
