from datetime import datetime, timedelta, timezone

from fastapi.testclient import TestClient

from agentic_checkout.app import create_app
from agentic_checkout.config import Settings
from agentic_checkout.domain import (
    Address, Channel, CheckoutRequest, Customer, Mandate, OrderStatus, PaymentMethod, Version,
)
from agentic_checkout.frontdoor.ap2 import sign
from agentic_checkout.orchestrator import CheckoutOrchestrator
from agentic_checkout.services import CATALOG
from agentic_checkout.simulate import run as simulate

HOME = Address(line1="1 Main St", city="Naperville", region="IL", postal_code="60540")
BUYER = Customer(id="cus_1", email="a@example.com", name="Priya Raman", username="praman",
                 order_count=3, account_age_days=400)


def request(**overrides) -> CheckoutRequest:
    base = dict(
        lines=[CATALOG["SKU-TEE"], CATALOG["SKU-PLAN"]],
        customer=BUYER,
        payment_method=PaymentMethod(token="tok_test_1"),
        shipping_address=HOME,
        billing_address=HOME,
    )
    return CheckoutRequest(**(base | overrides))


def mandate(settings: Settings, amount: int, **overrides) -> Mandate:
    base = dict(type="cart", merchant_id=settings.merchant_id, max_amount_cents=amount,
                expires_at=datetime.now(timezone.utc) + timedelta(hours=1))
    return sign(Mandate(**(base | overrides)), settings.ap2_dev_key)


def test_version_a_runs_all_eight_steps_without_ai():
    order = CheckoutOrchestrator(Settings(version=Version.A)).run(request())
    assert order.status is OrderStatus.CONFIRMED
    assert [r.step[0] for r in order.trace] == list("12345678")
    assert order.total_cents == order.subtotal_cents + order.tax_cents
    assert order.entitlements == ["ent:SKU-PLAN"]
    assert order.tokens_in == 0 and not any(r.ai_used for r in order.trace)


def test_version_b_uses_ai_only_at_decision_steps():
    order = CheckoutOrchestrator(Settings(version=Version.B)).run(request())
    assert order.status is OrderStatus.CONFIRMED
    ai_steps = {r.step for r in order.trace if r.ai_used}
    assert ai_steps == {"2_eligibility_fraud", "7_email", "8_recommendations"}
    assert order.tokens_in > 0
    assert order.email_variant == "subscription"


def test_ai_failure_falls_back_to_rules():
    class Broken:
        name = "broken"

        def ask(self, state, questions, facts=None):
            raise TimeoutError

    order = CheckoutOrchestrator(Settings(version=Version.B), decisions=Broken()).run(request())
    assert order.status is OrderStatus.CONFIRMED
    assert all(r.ai_fallback for r in order.trace if r.ai_used)


def test_risky_order_is_stopped_before_any_charge():
    orchestrator = CheckoutOrchestrator(Settings(version=Version.A))
    order = orchestrator.run(request(signals={"ip_country": "RO", "attempts_last_hour": 5}))
    assert order.status is OrderStatus.DECLINED
    assert not orchestrator.services.payments.charges


def test_stock_out_refunds_and_revokes():
    orchestrator = CheckoutOrchestrator(Settings(version=Version.A))
    orchestrator.services.inventory.stock["SKU-TEE"] = 0
    order = orchestrator.run(request())
    assert order.status is OrderStatus.REFUNDED
    assert order.charge_id in orchestrator.services.payments.refunded
    assert order.entitlements == [] and order.id not in orchestrator.services.entitlements.granted


def test_replayed_request_charges_once():
    orchestrator = CheckoutOrchestrator(Settings(version=Version.A))
    first = orchestrator.run(request(idempotency_key="k1"))
    second = orchestrator.run(request(idempotency_key="k1"))
    assert first.id == second.id
    assert len(orchestrator.services.payments.charges) == 1


def test_agent_order_needs_a_valid_mandate():
    settings = Settings(version=Version.A)
    orchestrator = CheckoutOrchestrator(settings)
    ok = orchestrator.run(request(channel=Channel.AGENT, mandate=mandate(settings, 100_000)))
    assert ok.status is OrderStatus.CONFIRMED

    missing = orchestrator.run(request(channel=Channel.AGENT))
    expired = orchestrator.run(request(
        channel=Channel.AGENT,
        mandate=mandate(settings, 100_000, expires_at=datetime.now(timezone.utc) - timedelta(minutes=1)),
    ))
    tampered = mandate(settings, 100).model_copy(update={"max_amount_cents": 100_000})
    forged = orchestrator.run(request(channel=Channel.AGENT, mandate=tampered))
    over_limit = orchestrator.run(request(channel=Channel.AGENT, mandate=mandate(settings, 100)))
    for order in (missing, expired, forged, over_limit):
        assert order.status is OrderStatus.DECLINED, order.failure
    assert len(orchestrator.services.payments.charges) == 1


def test_human_front_door_http():
    client = TestClient(create_app(Settings(version=Version.B)))
    body = request().model_dump(mode="json", include={
        "lines", "customer", "payment_method", "shipping_address", "billing_address", "signals"})
    response = client.post("/checkout", json=body, headers={"Idempotency-Key": "h1"})
    assert response.status_code == 200
    assert response.json()["status"] == "confirmed"
    assert response.json()["confirmation_page"]["recommendations"]


def test_agent_front_door_http_session_flow():
    settings = Settings(version=Version.B)
    client = TestClient(create_app(settings))
    created = client.post("/checkout_sessions", json={"items": [{"sku": "SKU-MUG", "quantity": 2}]})
    assert created.status_code == 201 and created.json()["status"] == "not_ready_for_payment"
    sid = created.json()["id"]

    updated = client.post(f"/checkout_sessions/{sid}", json={
        "buyer": BUYER.model_dump(), "fulfillment_address": HOME.model_dump()}).json()
    assert updated["status"] == "ready_for_payment"
    total = updated["totals"]["total_cents"]
    assert total == 3_600 + round(3_600 * 0.0625)  # merchant-computed, authoritative

    complete = {"payment_token": "tok_delegated_1",
                "mandate": mandate(settings, total).model_dump(mode="json")}
    done = client.post(f"/checkout_sessions/{sid}/complete", json=complete).json()
    assert done["status"] == "completed" and done["order"]["status"] == "confirmed"
    assert done["order"]["recommendations"]

    replay = client.post(f"/checkout_sessions/{sid}/complete", json=complete).json()
    assert replay["order"]["id"] == done["order"]["id"]
    assert len(client.app.state.orchestrator.services.payments.charges) == 1
    assert client.post(f"/checkout_sessions/{sid}/cancel").status_code == 409


def test_version_c_is_a_clear_placeholder():
    client = TestClient(create_app(Settings(version=Version.C)))
    body = request().model_dump(mode="json", include={
        "lines", "customer", "payment_method", "shipping_address", "billing_address"})
    assert client.post("/checkout", json=body).status_code == 501


def test_simulation_scorecard():
    a = simulate(200, Version.A, settings=Settings())
    b = simulate(200, Version.B, settings=Settings())
    assert a["tokens_in_per_order"] == 0
    assert b["tokens_in_per_order"] > 0 and b["cost_per_order"] > 0
    assert 0 < b["agent_share"] < 1 and b["fraud_recall"] > 0.5


def test_tax_rounds_down_to_the_cent():
    """D-025: tax is rounded down. B-FR-02's TX order is an exact half cent ($83.625)."""
    from agentic_checkout.services import FlatTaxEngine

    tax = FlatTaxEngine()
    austin = Address(line1="455 Oak Ave Apt 3B", city="Austin", region="TX", postal_code="78701")
    naperville = Address(line1="1 Main St", city="Naperville", region="IL", postal_code="60540")
    assert tax.tax_cents(133_800, austin) == 8_362  # $83.625 -> $83.62
    assert tax.tax_cents(4_499, naperville) == 281  # LEG-HP-01: $2.811875 -> $2.81
    assert tax.tax_cents(2_500, naperville) == 156  # B-FR-01: $1.5625 -> $1.56
