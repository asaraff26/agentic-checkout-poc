"""Local shop: cart page into the checkout flow (design/LOCAL_SHOP.md)."""
from fastapi.testclient import TestClient

from agentic_checkout.app import create_app
from agentic_checkout.config import Settings

FORM = {"email": "a@example.com", "line1": "1 Main St", "city": "Naperville", "region": "IL",
        "postal_code": "60540", "card": "tok_test_web", "ip_country": "US"}


def client() -> TestClient:
    return TestClient(create_app(Settings()))


def test_page_and_health():
    c = client()
    page = c.get("/")
    assert page.status_code == 200 and "Local shop" in page.text
    assert c.get("/health").json()["implementation"] == "python"


def test_new_cart_is_seeded_and_kept_by_cookie():
    c = client()
    first = c.get("/api/cart").json()
    assert {l["sku"] for l in first["lines"]} == {"SKU-TEE", "SKU-MUG", "SKU-CABLE"}
    assert first["subtotal_cents"] == 2 * 2_500 + 1_800 + 1_200
    assert c.get("/api/cart").json()["cart_id"] == first["cart_id"]


def test_set_and_remove_items():
    c = client()
    cart = c.post("/api/cart/items", data={"sku": "SKU-MOUSE", "quantity": "2"}).json()
    assert any(l["sku"] == "SKU-MOUSE" and l["quantity"] == 2 for l in cart["lines"])
    cart = c.post("/api/cart/items", data={"sku": "SKU-MUG", "quantity": "0"}).json()
    assert "SKU-MUG" not in {l["sku"] for l in cart["lines"]}
    assert c.post("/api/cart/items", data={"sku": "SKU-NOPE", "quantity": "1"}).status_code == 400
    assert c.post("/api/cart/items", data={"sku": "SKU-TEE", "quantity": "x"}).status_code == 400


def test_checkout_confirms_and_clears_cart():
    c = client()
    subtotal = c.get("/api/cart").json()["subtotal_cents"]
    order = c.post("/api/checkout", data=FORM, headers={"Idempotency-Key": "k1"}).json()
    assert order["status"] == "confirmed"
    assert order["total_cents"] == subtotal + order["tax_cents"]
    assert [r["step"][0] for r in order["trace"]] == list("12345678")
    assert c.get("/api/cart").json()["lines"] == []
    assert c.get(f"/api/orders/{order['order_id']}").json()["status"] == "confirmed"


def test_replayed_key_returns_same_order_without_second_charge():
    app = create_app(Settings())
    c = TestClient(app)
    first = c.post("/api/checkout", data=FORM, headers={"Idempotency-Key": "same"}).json()
    again = c.post("/api/checkout", data=FORM, headers={"Idempotency-Key": "same"}).json()
    assert again["order_id"] == first["order_id"]
    assert len(app.state.orchestrator.services.payments.charges) == 1


def test_declined_card_keeps_the_cart():
    c = client()
    order = c.post("/api/checkout", data=FORM | {"card": "tok_fail_web"}, headers={"Idempotency-Key": "k2"}).json()
    assert order["status"] == "failed" and order["charge_id"] is None
    assert c.get("/api/cart").json()["lines"]


def test_empty_cart_and_missing_fields_are_rejected():
    c = client()
    assert c.post("/api/checkout", data={"email": "a@example.com"}).status_code == 400
    for sku in ("SKU-TEE", "SKU-MUG", "SKU-CABLE"):
        c.post("/api/cart/items", data={"sku": sku, "quantity": "0"})
    assert c.post("/api/checkout", data=FORM).json()["detail"] == "cart is empty"


def test_unknown_store_backend_is_rejected():
    import pytest
    with pytest.raises(ValueError):
        create_app(Settings(store_backend="nope"))


def test_dynamodb_backend_needs_an_endpoint(monkeypatch):
    import pytest
    pytest.importorskip("boto3")
    monkeypatch.delenv("AWS_ENDPOINT_URL", raising=False)
    monkeypatch.delenv("ALLOW_REAL_AWS", raising=False)
    with pytest.raises(RuntimeError, match="AWS_ENDPOINT_URL"):
        create_app(Settings(store_backend="dynamodb"))
