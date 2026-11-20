"""In-memory stand-ins for the systems the checkout talks to. Test data only, no real money.

Each class is the seam where a real integration goes later (payment processor,
tax engine, inventory, entitlements, email, recommender).
"""
from __future__ import annotations

import uuid
from dataclasses import dataclass, field

from .domain import Address, CartLine, Order

CATALOG: dict[str, CartLine] = {
    line.sku: line
    for line in [
        CartLine(sku="SKU-TEE", name="T-shirt", unit_price_cents=2_500),
        CartLine(sku="SKU-MUG", name="Ceramic mug", unit_price_cents=1_800, tags=["fragile"]),
        CartLine(sku="SKU-LAPTOP", name="Laptop", unit_price_cents=129_900),
        CartLine(sku="SKU-CASE", name="Laptop case", unit_price_cents=3_900),
        CartLine(sku="SKU-CLEAN", name="Screen cleaner", unit_price_cents=900, tags=["hazmat"]),
        CartLine(sku="SKU-PLAN", name="Pro plan (monthly)", unit_price_cents=1_999, tags=["subscription"]),
        CartLine(sku="SKU-CABLE", name="USB-C cable", unit_price_cents=1_200),
        CartLine(sku="SKU-MOUSE", name="Wireless mouse", unit_price_cents=3_400),
    ]
}


class PaymentError(Exception):
    pass


class StockOut(Exception):
    pass


class FakePaymentGateway:
    """Charges exactly once per idempotency key. A token starting with tok_fail is declined."""

    def __init__(self) -> None:
        self.charges: dict[str, int] = {}
        self.refunded: set[str] = set()
        self._by_key: dict[str, str] = {}

    def charge(self, token: str, amount_cents: int, idempotency_key: str) -> str:
        if idempotency_key in self._by_key:
            return self._by_key[idempotency_key]
        if token.startswith("tok_fail"):
            raise PaymentError("card_declined")
        charge_id = f"ch_{uuid.uuid4().hex[:12]}"
        self.charges[charge_id] = amount_cents
        self._by_key[idempotency_key] = charge_id
        return charge_id

    def refund(self, charge_id: str) -> None:
        self.refunded.add(charge_id)


class FlatTaxEngine:
    RATES = {"CA": 0.0725, "IL": 0.0625, "NY": 0.04, "TX": 0.0625}

    def tax_cents(self, subtotal_cents: int, ship_to: Address) -> int:
        return round(subtotal_cents * self.RATES.get(ship_to.region, 0.05))


class InMemoryInventory:
    def __init__(self, default_stock: int = 1_000) -> None:
        self.default_stock = default_stock
        self.stock: dict[str, int] = {}

    def available(self, sku: str) -> int:
        return self.stock.get(sku, self.default_stock)

    def reserve(self, lines: list[CartLine]) -> None:
        """All or nothing."""
        for line in lines:
            if self.available(line.sku) < line.quantity:
                raise StockOut(line.sku)
        for line in lines:
            self.stock[line.sku] = self.available(line.sku) - line.quantity


class Entitlements:
    def __init__(self) -> None:
        self.granted: dict[str, list[str]] = {}

    def grant(self, order: Order) -> list[str]:
        items = [f"ent:{line.sku}" for line in order.request.lines if "subscription" in line.tags]
        self.granted[order.id] = items
        return items

    def revoke(self, order_id: str) -> None:
        self.granted.pop(order_id, None)


class EmailSender:
    def __init__(self) -> None:
        self.sent: list[tuple[str, str, str]] = []

    def send(self, to: str, variant: str, order_id: str) -> None:
        self.sent.append((to, variant, order_id))


class StaticRecommender:
    """The 'existing recommender': a fixed shortlist minus what was just bought."""

    def shortlist(self, order: Order) -> list[str]:
        bought = {line.sku for line in order.request.lines}
        return [sku for sku in CATALOG if sku not in bought]


@dataclass
class Services:
    payments: FakePaymentGateway = field(default_factory=FakePaymentGateway)
    tax: FlatTaxEngine = field(default_factory=FlatTaxEngine)
    inventory: InMemoryInventory = field(default_factory=InMemoryInventory)
    entitlements: Entitlements = field(default_factory=Entitlements)
    email: EmailSender = field(default_factory=EmailSender)
    recommender: StaticRecommender = field(default_factory=StaticRecommender)
