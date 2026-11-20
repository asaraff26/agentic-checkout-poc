"""Step 6: warehouse routing and inventory update. Hybrid for routing, code for inventory.

Default routing is a rule. In version B, orders that look like exceptions are
classified by an AI decision task. The stock decrement is always code.
TODO: run routing and the inventory update in parallel, and handle split / backorder.
"""
from __future__ import annotations

from ..decisions import Kind, Question
from ..domain import Order
from ..services import StockOut
from .base import StepContext, StepFailed

NAME = "6_routing_inventory"

QUESTIONS = {
    "routing_class": Question(
        Kind.CHOICE,
        "How should this order be routed?",
        {"standard": "Ship from the default warehouse.",
         "split": "Ship from more than one warehouse.",
         "backorder": "Some items must wait for stock.",
         "special_handling": "Fragile or hazardous items need a special facility."},
    )
}

WAREHOUSES = {"standard": "WH-CENTRAL", "split": "WH-CENTRAL+WH-WEST",
              "backorder": "WH-CENTRAL", "special_handling": "WH-SPECIAL"}


def run(order: Order, ctx: StepContext) -> str:
    tags = sorted({tag for line in order.request.lines for tag in line.tags})
    is_exception = bool({"fragile", "hazmat"} & set(tags))

    routing = "special_handling" if is_exception else "standard"  # the default rules
    if is_exception:
        state = f"Order lines: {[line.model_dump() for line in order.request.lines]}"
        result = ctx.ask(state, QUESTIONS, {"tags": tags})
        if result is not None:
            routing = str(result.answers["routing_class"].value)
    order.routing_class = routing
    order.warehouse = WAREHOUSES.get(routing, "WH-CENTRAL")

    try:
        ctx.services.inventory.reserve(order.request.lines)
    except StockOut as err:
        raise StepFailed(f"stock-out on {err}") from err
    return f"{routing} via {order.warehouse}"
