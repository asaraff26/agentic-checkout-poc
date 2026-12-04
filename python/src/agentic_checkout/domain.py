"""Domain model shared by every step and both front doors. Money is integer cents."""
from __future__ import annotations

import uuid
from datetime import datetime
from enum import Enum

from pydantic import BaseModel, Field


class Version(str, Enum):
    A = "A"  # baseline, no AI
    B = "B"  # AI decision tasks inside a deterministic orchestrator
    C = "C"  # full agent drives the checkout (contrast case)


class Channel(str, Enum):
    HUMAN = "human"  # front door H: a person on the web/app
    AGENT = "agent"  # front door A: an AI shopping agent (ACP + AP2); "version D"


class FraudVerdict(str, Enum):
    APPROVE = "approve"
    REVIEW = "review"
    DECLINE = "decline"


class OrderStatus(str, Enum):
    DRAFT = "draft"
    CONFIRMED = "confirmed"
    IN_REVIEW = "in_review"
    DECLINED = "declined"
    FAILED = "failed"      # failed before any money moved
    REFUNDED = "refunded"  # failed after the charge; compensated


class CartLine(BaseModel):
    sku: str
    name: str
    unit_price_cents: int
    quantity: int = 1
    tags: list[str] = Field(default_factory=list)  # e.g. "subscription", "fragile", "hazmat"


class Address(BaseModel):
    line1: str
    city: str
    region: str
    postal_code: str
    country: str = "US"


class PaymentMethod(BaseModel):
    token: str  # tokenized only; this POC never sees a card number
    last4: str = "4242"


class Customer(BaseModel):
    id: str
    email: str
    name: str = ""  # full name, e.g. "Priya Raman"
    username: str = ""  # account sign-in name, e.g. "praman"
    order_count: int = 0
    account_age_days: int = 0


class Mandate(BaseModel):
    """Simplified AP2 mandate. Align field names with the AP2 spec before going further."""

    type: str  # "cart" (human present) or "intent" (human not present)
    merchant_id: str
    max_amount_cents: int  # cart mandate: the exact total; intent mandate: the spending limit
    currency: str = "USD"
    expires_at: datetime
    human_present: bool = True
    signature: str = ""


class CheckoutRequest(BaseModel):
    lines: list[CartLine]
    customer: Customer
    payment_method: PaymentMethod
    shipping_address: Address
    billing_address: Address
    channel: Channel = Channel.HUMAN
    # Risk signals: ip_country, attempts_last_hour, device_id, ...
    signals: dict[str, str | int | float | bool] = Field(default_factory=dict)
    mandate: Mandate | None = None
    idempotency_key: str | None = None


class StepRecord(BaseModel):
    """One line of the audit trail, and the raw material for the token scorecard."""

    step: str
    outcome: str  # "ok", "failed", "skipped"
    note: str = ""
    ai_used: bool = False
    ai_source: str = ""        # which decision client answered
    ai_fallback: bool = False  # AI was tried, then the rules decided
    tokens_in: int = 0
    tokens_out: int = 0
    latency_ms: float = 0.0


class Order(BaseModel):
    id: str = Field(default_factory=lambda: f"ord_{uuid.uuid4().hex[:12]}")
    request: CheckoutRequest
    status: OrderStatus = OrderStatus.DRAFT
    failure: str = ""

    subtotal_cents: int = 0
    tax_cents: int = 0
    total_cents: int = 0

    fraud_verdict: FraudVerdict | None = None
    charge_id: str | None = None
    entitlements: list[str] = Field(default_factory=list)
    warehouse: str | None = None
    routing_class: str = "standard"
    email_variant: str | None = None
    recommendations: list[str] = Field(default_factory=list)

    trace: list[StepRecord] = Field(default_factory=list)

    @property
    def tokens_in(self) -> int:
        return sum(r.tokens_in for r in self.trace)

    @property
    def tokens_out(self) -> int:
        return sum(r.tokens_out for r in self.trace)
