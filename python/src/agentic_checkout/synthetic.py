"""Synthetic orders with labeled fraud cases. No real customer data, ever.

Fraud labels are correlated with the risk signals but noisy on purpose, so neither
the rules nor a model can score 100%.
TODO: richer signals (device, velocity, history) and a held-out labeled set.
"""
from __future__ import annotations

import random
from datetime import datetime, timedelta, timezone

from .config import Settings
from .domain import Address, Channel, CheckoutRequest, Customer, Mandate, PaymentMethod
from .frontdoor.ap2 import sign
from .services import CATALOG, FlatTaxEngine

REGIONS = [("Naperville", "IL", "60540"), ("San Jose", "CA", "95112"), ("Austin", "TX", "73301"), ("Albany", "NY", "12207")]


def make_orders(n: int, settings: Settings, seed: int = 7, agent_share: float = 0.3,
                fraud_rate: float = 0.08) -> list[tuple[CheckoutRequest, bool]]:
    """Returns (request, is_fraud) pairs."""
    rng = random.Random(seed)
    tax = FlatTaxEngine()
    orders = []
    for i in range(n):
        is_fraud = rng.random() < fraud_rate
        city, region, postal = rng.choice(REGIONS)
        address = Address(line1=f"{rng.randint(1, 999)} Main St", city=city, region=region, postal_code=postal)
        lines = [
            CATALOG[sku].model_copy(update={"quantity": rng.randint(1, 2)})
            for sku in rng.sample(sorted(CATALOG), rng.randint(1, 3))
        ]
        risky = is_fraud and rng.random() < 0.8 or (not is_fraud and rng.random() < 0.03)
        customer = Customer(
            id=f"cus_{i}", email=f"user{i}@example.com", name=f"User {i}", username=f"user{i}",
            order_count=0 if risky else rng.randint(0, 12),
            account_age_days=rng.randint(0, 5) if risky else rng.randint(10, 900),
        )
        signals = {
            "ip_country": rng.choice(["RO", "NG", "BR"]) if risky else "US",
            "attempts_last_hour": rng.randint(3, 6) if risky and rng.random() < 0.6 else rng.randint(0, 1),
        }
        channel = Channel.AGENT if rng.random() < agent_share else Channel.HUMAN
        mandate = None
        if channel is Channel.AGENT:
            subtotal = sum(line.unit_price_cents * line.quantity for line in lines)
            total = subtotal + tax.tax_cents(subtotal, address)
            human_present = rng.random() < 0.7
            mandate = sign(
                Mandate(
                    type="cart" if human_present else "intent",
                    merchant_id=settings.merchant_id,
                    max_amount_cents=total if human_present else total + 5_000,
                    expires_at=datetime.now(timezone.utc) + timedelta(hours=1),
                    human_present=human_present,
                ),
                settings.ap2_dev_key,
            )
        orders.append((
            CheckoutRequest(
                lines=lines, customer=customer, payment_method=PaymentMethod(token=f"tok_test_{i}"),
                shipping_address=address, billing_address=address, channel=channel,
                signals=signals, mandate=mandate, idempotency_key=f"sim-{seed}-{i}",
            ),
            is_fraud,
        ))
    return orders
