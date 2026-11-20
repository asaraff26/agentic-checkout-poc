"""Front door A: an AI shopping agent checks out through ACP-style checkout sessions.

Simplified ACP shape: create, update, retrieve, complete, cancel. Every response
returns the full, authoritative cart (tax and totals computed here), so the agent
never calculates prices. `complete` carries the delegated payment token and the
AP2 mandate, then hands over to the same orchestrator the human door uses.

TODO: align request/response fields with the ACP spec snapshot you target, add
request signing, webhook events, and the delegated-payment token limits check.
"""
from __future__ import annotations

import uuid

from fastapi import APIRouter, Header, HTTPException
from pydantic import BaseModel, Field

from ..domain import (
    Address, CartLine, Channel, CheckoutRequest, Customer, Mandate, Order, OrderStatus, PaymentMethod,
)
from ..orchestrator import CheckoutOrchestrator
from ..services import CATALOG


class SessionItem(BaseModel):
    sku: str
    quantity: int = 1


class SessionBody(BaseModel):
    items: list[SessionItem] | None = None
    buyer: Customer | None = None
    fulfillment_address: Address | None = None


class CompleteBody(BaseModel):
    payment_token: str  # delegated, spend-limited token; the merchant never sees the card
    mandate: Mandate    # AP2 proof of what the human approved
    billing_address: Address | None = None
    signals: dict[str, str | int | float | bool] = Field(default_factory=dict)


class Session(BaseModel):
    id: str = Field(default_factory=lambda: f"cs_{uuid.uuid4().hex[:12]}")
    status: str = "not_ready_for_payment"
    items: list[SessionItem] = Field(default_factory=list)
    buyer: Customer | None = None
    fulfillment_address: Address | None = None
    order: Order | None = None


class AcpSessions:
    """Session logic, kept free of HTTP so it can be tested and reused (e.g. over MCP)."""

    def __init__(self, orchestrator: CheckoutOrchestrator) -> None:
        self.orchestrator = orchestrator
        self.sessions: dict[str, Session] = {}

    def create(self, body: SessionBody) -> Session:
        session = Session()
        self.sessions[session.id] = session
        return self.update(session.id, body)

    def get(self, session_id: str) -> Session:
        if session_id not in self.sessions:
            raise KeyError(session_id)
        return self.sessions[session_id]

    def update(self, session_id: str, body: SessionBody) -> Session:
        session = self.get(session_id)
        if session.status in ("completed", "canceled"):
            raise ValueError(f"session is {session.status}")
        if body.items is not None:
            unknown = [item.sku for item in body.items if item.sku not in CATALOG]
            if unknown:
                raise ValueError(f"unknown sku: {unknown}")
            session.items = body.items
        session.buyer = body.buyer or session.buyer
        session.fulfillment_address = body.fulfillment_address or session.fulfillment_address
        ready = session.items and session.buyer and session.fulfillment_address
        session.status = "ready_for_payment" if ready else "not_ready_for_payment"
        return session

    def cancel(self, session_id: str) -> Session:
        session = self.get(session_id)
        if session.status == "completed":
            raise ValueError("session is completed")
        session.status = "canceled"
        return session

    def complete(self, session_id: str, body: CompleteBody, idempotency_key: str | None) -> Session:
        session = self.get(session_id)
        if session.status == "completed":
            return session  # replay: same order, no second charge
        if session.status != "ready_for_payment":
            raise ValueError(f"session is {session.status}")
        request = CheckoutRequest(
            lines=self._lines(session),
            customer=session.buyer,
            payment_method=PaymentMethod(token=body.payment_token),
            shipping_address=session.fulfillment_address,
            billing_address=body.billing_address or session.fulfillment_address,
            channel=Channel.AGENT,
            signals=body.signals,
            mandate=body.mandate,
            idempotency_key=idempotency_key or f"acp:{session.id}",
        )
        session.order = self.orchestrator.run(request)
        if session.order.status is OrderStatus.CONFIRMED:
            session.status = "completed"
        return session

    @staticmethod
    def _lines(session: Session) -> list[CartLine]:
        return [CATALOG[item.sku].model_copy(update={"quantity": item.quantity}) for item in session.items]

    def view(self, session: Session) -> dict:
        """The authoritative cart, as the merchant computes it."""
        lines = self._lines(session)
        subtotal = sum(line.unit_price_cents * line.quantity for line in lines)
        tax = (
            self.orchestrator.services.tax.tax_cents(subtotal, session.fulfillment_address)
            if session.fulfillment_address else 0
        )
        view = {
            "id": session.id,
            "status": session.status,
            "currency": self.orchestrator.settings.currency,
            "line_items": [line.model_dump() for line in lines],
            "totals": {"subtotal_cents": subtotal, "tax_cents": tax, "total_cents": subtotal + tax},
        }
        if session.order is not None:
            order = session.order
            view["order"] = {
                "id": order.id,
                "status": order.status.value,
                "message": order.failure,
                # No page for an agent to look at: recommendations go back as data.
                "recommendations": order.recommendations,
            }
        return view


def router(orchestrator: CheckoutOrchestrator) -> APIRouter:
    api = APIRouter(prefix="/checkout_sessions", tags=["agent front door (ACP)"])
    sessions = AcpSessions(orchestrator)

    def guarded(action) -> dict:
        try:
            return sessions.view(action())
        except KeyError:
            raise HTTPException(404, "session not found") from None
        except ValueError as err:
            raise HTTPException(409, str(err)) from None

    @api.post("", status_code=201)
    def create(body: SessionBody) -> dict:
        return guarded(lambda: sessions.create(body))

    @api.get("/{session_id}")
    def retrieve(session_id: str) -> dict:
        return guarded(lambda: sessions.get(session_id))

    @api.post("/{session_id}")
    def update(session_id: str, body: SessionBody) -> dict:
        return guarded(lambda: sessions.update(session_id, body))

    @api.post("/{session_id}/complete")
    def complete(session_id: str, body: CompleteBody, idempotency_key: str | None = Header(default=None)) -> dict:
        return guarded(lambda: sessions.complete(session_id, body, idempotency_key))

    @api.post("/{session_id}/cancel")
    def cancel(session_id: str) -> dict:
        return guarded(lambda: sessions.cancel(session_id))

    return api
