"""Step 2: payment eligibility and fraud check. Hybrid.

Hard checks (token present, order limit, mandate valid) are always code.
Fraud risk is rules in version A and an AI decision task in version B,
with the rules as the fallback. This is the only AI call on the critical path.
"""
from __future__ import annotations

from ..decisions import Kind, Question
from ..domain import Channel, FraudVerdict, Order
from .base import StepContext, StepFailed

NAME = "2_eligibility_fraud"

QUESTIONS = {
    "fraudulent": Question(
        Kind.NOUL,
        "Is this order fraudulent?",
        {"true": "The signals point to a stolen card or account takeover.",
         "false": "The order looks like a normal purchase by the account owner."},
    ),
    "fraud_action": Question(
        Kind.CHOICE,
        "What should happen to this order?",
        {"approve": "Low risk; let it through.",
         "review": "Unclear; hold for a human reviewer.",
         "decline": "High risk; refuse the order."},
    ),
}


def fraud_facts(order: Order) -> dict:
    r = order.request
    return {
        "order_value_cents": order.subtotal_cents,
        "account_age_days": r.customer.account_age_days,
        "order_count": r.customer.order_count,
        "billing_country": r.billing_address.country,
        "ip_country": r.signals.get("ip_country", r.billing_address.country),
        "attempts_last_hour": r.signals.get("attempts_last_hour", 0),
        "channel": r.channel.value,
        "human_present": r.mandate.human_present if r.mandate else True,
    }


def rules_verdict(facts: dict) -> FraudVerdict:
    """The baseline fraud rules (version A, and the fallback in version B)."""
    score = 0
    if facts["ip_country"] != facts["billing_country"]:
        score += 40
    if facts["attempts_last_hour"] >= 3:
        score += 40
    if facts["account_age_days"] < 7 and facts["order_value_cents"] > 50_000:
        score += 30
    if facts["channel"] == "agent" and not facts["human_present"]:
        score += 10
    if score >= 70:
        return FraudVerdict.DECLINE
    if score >= 40:
        return FraudVerdict.REVIEW
    return FraudVerdict.APPROVE


def run(order: Order, ctx: StepContext) -> str:
    request = order.request
    if not request.payment_method.token:
        raise StepFailed("no payment token")
    if order.subtotal_cents > ctx.settings.max_order_cents:
        raise StepFailed("order exceeds the limit")
    if request.channel is Channel.AGENT:
        problems = ctx.mandates.problems(request.mandate, order.subtotal_cents)
        if problems:
            raise StepFailed("; ".join(problems))

    facts = fraud_facts(order)
    state = "Order risk signals: " + ", ".join(f"{k}={v}" for k, v in facts.items())
    result = ctx.ask(state, QUESTIONS, facts)
    if result is None:
        order.fraud_verdict = rules_verdict(facts)
        return f"rules: {order.fraud_verdict.value}"
    order.fraud_verdict = FraudVerdict(result.answers["fraud_action"].value)
    return f"ai: {order.fraud_verdict.value} (p_fraud={result.answers['fraudulent'].probabilities.get('true', 0):.2f})"
