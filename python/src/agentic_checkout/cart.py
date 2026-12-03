"""Cart and order stores for the local shop. See design/LOCAL_SHOP.md.

The in-memory stores here are the default (STORE_BACKEND=memory). The DynamoDB
versions, for the AWS Emulator or a real account, are in aws_store.py.
"""
from __future__ import annotations

import threading
import uuid
from dataclasses import dataclass, field
from typing import Protocol

from .domain import CartLine
from .services import CATALOG

# A new cart starts with a few items so the page has something to show.
STARTER_CART = {"SKU-TEE": 2, "SKU-MUG": 1, "SKU-CABLE": 1}
_CATALOG_ORDER = {sku: i for i, sku in enumerate(CATALOG)}


def new_cart_id() -> str:
    return f"cart_{uuid.uuid4().hex[:12]}"


def check_quantity(sku: str, quantity: int) -> None:
    if sku not in CATALOG:
        raise ValueError(f"unknown sku: {sku}")
    if quantity < 0:
        raise ValueError("quantity must be 0 or more")


@dataclass
class Cart:
    id: str
    quantities: dict[str, int] = field(default_factory=dict)  # sku -> quantity
    version: int = 0  # bumped on every change

    def lines(self) -> list[CartLine]:
        """In catalog order, so every store shows the same cart the same way."""
        skus = sorted(self.quantities, key=_CATALOG_ORDER.__getitem__)
        return [CATALOG[sku].model_copy(update={"quantity": self.quantities[sku]}) for sku in skus]

    def view(self) -> dict:
        lines = self.lines()
        return {
            "cart_id": self.id,
            "version": self.version,
            "lines": [
                {"sku": l.sku, "name": l.name, "unit_price_cents": l.unit_price_cents,
                 "quantity": l.quantity, "line_total_cents": l.unit_price_cents * l.quantity}
                for l in lines
            ],
            "subtotal_cents": sum(l.unit_price_cents * l.quantity for l in lines),
        }


class CartStore(Protocol):
    def get_or_create(self, cart_id: str | None) -> Cart: ...
    def set_quantity(self, cart: Cart, sku: str, quantity: int) -> Cart: ...
    def clear(self, cart: Cart) -> Cart: ...


class OrderStore(Protocol):
    """Keeps the order view the shop returns, by order ID and by idempotency key."""

    def save(self, view: dict, idempotency_key: str) -> None: ...
    def get(self, order_id: str) -> dict | None: ...
    def find_by_key(self, idempotency_key: str) -> dict | None: ...


class MemoryCartStore:
    def __init__(self) -> None:
        self._carts: dict[str, Cart] = {}
        self._lock = threading.Lock()

    def get_or_create(self, cart_id: str | None) -> Cart:
        with self._lock:
            if cart_id and cart_id in self._carts:
                return self._carts[cart_id]
            cart = Cart(id=new_cart_id(), quantities=dict(STARTER_CART))
            self._carts[cart.id] = cart
            return cart

    def set_quantity(self, cart: Cart, sku: str, quantity: int) -> Cart:
        check_quantity(sku, quantity)
        with self._lock:
            if quantity == 0:
                cart.quantities.pop(sku, None)
            else:
                cart.quantities[sku] = quantity
            cart.version += 1
        return cart

    def clear(self, cart: Cart) -> Cart:
        with self._lock:
            cart.quantities.clear()
            cart.version += 1
        return cart


class MemoryOrderStore:
    def __init__(self) -> None:
        self._by_id: dict[str, dict] = {}
        self._by_key: dict[str, str] = {}

    def save(self, view: dict, idempotency_key: str) -> None:
        self._by_id[view["order_id"]] = view
        self._by_key[idempotency_key] = view["order_id"]

    def get(self, order_id: str) -> dict | None:
        return self._by_id.get(order_id)

    def find_by_key(self, idempotency_key: str) -> dict | None:
        order_id = self._by_key.get(idempotency_key)
        return self._by_id.get(order_id) if order_id else None
