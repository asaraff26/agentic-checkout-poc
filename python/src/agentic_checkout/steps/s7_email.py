"""Step 7: confirmation email. Code; AI may pick the template variant.

Runs after the order is confirmed and never rolls it back. The email goes to the
human on both front doors.
TODO: retry asynchronously on failure; optional generated personal line (needs a writing model).
"""
from __future__ import annotations

from ..decisions import Kind, Question
from ..domain import Order
from .base import StepContext

NAME = "7_email"

QUESTIONS = {
    "email_variant": Question(
        Kind.CHOICE,
        "Which confirmation email fits this order best?",
        {"standard": "Regular order confirmation.",
         "first_order": "Welcome note for a first-time customer.",
         "subscription": "Explains billing dates for a new plan."},
    )
}


def run(order: Order, ctx: StepContext) -> str:
    request = order.request
    tags = sorted({tag for line in request.lines for tag in line.tags})
    facts = {"order_count": request.customer.order_count, "tags": tags}
    state = f"Customer with {request.customer.order_count} earlier orders bought items tagged {tags}."
    result = ctx.ask(state, QUESTIONS, facts)
    order.email_variant = str(result.answers["email_variant"].value) if result else "standard"
    ctx.services.email.send(request.customer.email, order.email_variant, order.id)
    return order.email_variant
