"""Front door H: a person on the web or app posts their cart."""
from __future__ import annotations

from fastapi import APIRouter, Header
from pydantic import BaseModel, Field

from ..domain import Address, CartLine, Channel, CheckoutRequest, Customer, PaymentMethod
from ..orchestrator import CheckoutOrchestrator


class HumanCheckoutBody(BaseModel):
    lines: list[CartLine]
    customer: Customer
    payment_method: PaymentMethod
    shipping_address: Address
    billing_address: Address
    signals: dict[str, str | int | float | bool] = Field(default_factory=dict)


def router(orchestrator: CheckoutOrchestrator) -> APIRouter:
    api = APIRouter(tags=["human front door"])

    @api.post("/checkout")
    def checkout(body: HumanCheckoutBody, idempotency_key: str | None = Header(default=None)) -> dict:
        request = CheckoutRequest(**body.model_dump(), channel=Channel.HUMAN, idempotency_key=idempotency_key)
        order = orchestrator.run(request)
        return {
            "order_id": order.id,
            "status": order.status.value,
            "message": order.failure,
            "total_cents": order.total_cents,
            # A person gets a confirmation page; the recommendations are part of it.
            "confirmation_page": {"recommendations": order.recommendations},
        }

    return api
