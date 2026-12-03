"""The local shop on DynamoDB in the AWS Emulator (design/LOCAL_SHOP.md).

Skipped unless the emulator is running and this shell points at it:
    aws-emulator --telemetry off &
    source ../scripts/aws-emulator-env.sh
    pytest tests/test_aws_emulator.py
"""
import os
import uuid

import pytest

if "127.0.0.1" not in os.getenv("AWS_ENDPOINT_URL", ""):
    pytest.skip("AWS Emulator not configured (source scripts/aws-emulator-env.sh)", allow_module_level=True)
pytest.importorskip("boto3")

from fastapi.testclient import TestClient  # noqa: E402

from agentic_checkout.app import create_app  # noqa: E402
from agentic_checkout.config import Settings  # noqa: E402

FORM = {"email": "a@example.com", "line1": "1 Main St", "city": "Naperville", "region": "IL",
        "postal_code": "60540", "card": "tok_test_web", "ip_country": "US"}


@pytest.fixture(scope="module")
def settings():
    return Settings(store_backend="dynamodb", dynamo_table=f"test-shop-{uuid.uuid4().hex[:8]}")


def test_cart_and_order_live_in_dynamodb(settings):
    c = TestClient(create_app(settings))
    assert c.get("/health").json()["store_backend"] == "dynamodb"
    cart = c.post("/api/cart/items", data={"sku": "SKU-MOUSE", "quantity": "2"}).json()
    assert cart["version"] == 1 and any(l["sku"] == "SKU-MOUSE" for l in cart["lines"])

    order = c.post("/api/checkout", data=FORM, headers={"Idempotency-Key": "dyn-1"}).json()
    assert order["status"] == "confirmed"
    assert c.get("/api/cart").json()["lines"] == []

    # A second app on the same table (a restart, as far as the shop knows) still has the order,
    # and a replayed key returns it without running the checkout again.
    fresh = TestClient(create_app(settings), cookies={"cart_id": cart["cart_id"]})
    assert fresh.get(f"/api/orders/{order['order_id']}").json() == order
    assert fresh.post("/api/checkout", data=FORM, headers={"Idempotency-Key": "dyn-1"}).json() == order
    assert fresh.get("/api/cart").json()["cart_id"] == cart["cart_id"]
