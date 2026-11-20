"""Step 5: grant entitlements and set up the subscription. Code only.

Must be exact and reversible. If it cannot complete, the orchestrator refunds step 4.
"""
from __future__ import annotations

from ..domain import Order
from .base import StepContext, StepFailed

NAME = "5_entitlements"


def run(order: Order, ctx: StepContext) -> str:
    try:
        order.entitlements = ctx.services.entitlements.grant(order)
    except Exception as err:
        raise StepFailed(f"entitlements failed: {err}") from err
    return f"granted {len(order.entitlements)}"
