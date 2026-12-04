"""Local shop: a cart page that feeds front door H. See design/LOCAL_SHOP.md.

The page itself is web/shop.html at the repo root, shared with the Java implementation.
Request bodies are form-encoded and parsed here, so no extra dependency is needed.
"""
from __future__ import annotations

import threading
import uuid
from pathlib import Path
from urllib.parse import parse_qs

from fastapi import APIRouter, HTTPException, Request, Response
from fastapi.responses import FileResponse

from ..cart import CartStore, MemoryCartStore, MemoryOrderStore, OrderStore
from ..domain import Address, Channel, CheckoutRequest, Customer, Order, OrderStatus, PaymentMethod
from ..orchestrator import CheckoutOrchestrator
from ..services import CATALOG

PAGE = Path(__file__).resolve().parents[4] / "web" / "shop.html"
COOKIE = "cart_id"
REQUIRED = ("email", "line1", "city", "region", "postal_code", "card")


def order_view(order: Order) -> dict:
    return {
        "order_id": order.id,
        "status": order.status.value,
        "message": order.failure,
        "subtotal_cents": order.subtotal_cents,
        "tax_cents": order.tax_cents,
        "total_cents": order.total_cents,
        "fraud_verdict": order.fraud_verdict.value if order.fraud_verdict else None,
        "charge_id": order.charge_id,
        "warehouse": order.warehouse,
        "email_variant": order.email_variant,
        "recommendations": order.recommendations,
        "trace": [
            {"step": r.step, "outcome": r.outcome, "note": r.note, "ai_used": r.ai_used,
             "ai_fallback": r.ai_fallback, "tokens_in": r.tokens_in, "tokens_out": r.tokens_out}
            for r in order.trace
        ],
    }


async def _form(request: Request) -> dict[str, str]:
    raw = (await request.body()).decode()
    return {k: v[0].strip() for k, v in parse_qs(raw).items()}


def router(orchestrator: CheckoutOrchestrator, carts: CartStore | None = None,
           orders: OrderStore | None = None) -> APIRouter:
    carts = carts or MemoryCartStore()
    orders = orders or MemoryOrderStore()
    checkout_lock = threading.Lock()  # the orchestrator and in-memory services are not thread-safe
    api = APIRouter(tags=["local shop"])

    def cart_for(request: Request, response: Response):
        cart = carts.get_or_create(request.cookies.get(COOKIE))
        response.set_cookie(COOKIE, cart.id, httponly=True, samesite="lax")
        return cart

    @api.get("/", include_in_schema=False)
    def page() -> FileResponse:
        return FileResponse(PAGE, media_type="text/html")

    @api.get("/api/catalog")
    def catalog() -> list[dict]:
        return [{"sku": l.sku, "name": l.name, "unit_price_cents": l.unit_price_cents, "tags": l.tags}
                for l in CATALOG.values()]

    @api.get("/api/cart")
    def get_cart(request: Request, response: Response) -> dict:
        return cart_for(request, response).view()

    @api.post("/api/cart/items")
    async def set_item(request: Request, response: Response) -> dict:
        form = await _form(request)
        cart = cart_for(request, response)
        quantity = form.get("quantity", "")
        if not quantity.lstrip("-").isdigit():
            raise HTTPException(400, "quantity must be a whole number")
        try:
            carts.set_quantity(cart, form.get("sku", ""), int(quantity))
        except ValueError as err:
            raise HTTPException(400, str(err))
        return cart.view()

    @api.post("/api/checkout")
    async def checkout(request: Request, response: Response) -> dict:
        form = await _form(request)
        missing = [f for f in REQUIRED if not form.get(f)]
        if missing:
            raise HTTPException(400, "missing: " + ", ".join(missing))
        cart = cart_for(request, response)
        key = request.headers.get("idempotency-key") or f"web-{uuid.uuid4().hex}"
        replay = orders.find_by_key(key)
        if replay:  # same order, even though a confirmed order emptied the cart
            return replay
        lines = cart.lines()
        if not lines:
            raise HTTPException(400, "cart is empty")

        address = Address(line1=form["line1"], city=form["city"], region=form["region"],
                          postal_code=form["postal_code"])
        checkout_request = CheckoutRequest(
            lines=lines,
            # Fixed demo shopper: an established account, so a normal order passes the fraud check.
            customer=Customer(id="cus_web_demo", email=form["email"], name="Demo Shopper", username="demo",
                              order_count=3, account_age_days=400),
            payment_method=PaymentMethod(token=form["card"]),
            shipping_address=address,
            billing_address=address,
            channel=Channel.HUMAN,
            signals={"ip_country": form.get("ip_country") or "US", "attempts_last_hour": 0},
            idempotency_key=key,
        )
        with checkout_lock:
            order = orchestrator.run(checkout_request)
        view = order_view(order)
        orders.save(view, key)
        if order.status is OrderStatus.CONFIRMED:
            carts.clear(cart)
        return view

    @api.get("/api/orders/{order_id}")
    def get_order(order_id: str) -> dict:
        view = orders.get(order_id)
        if view is None:
            raise HTTPException(404, "order not found")
        return view

    return api
