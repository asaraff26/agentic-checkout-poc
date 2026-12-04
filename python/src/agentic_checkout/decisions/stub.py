"""Offline stand-in for the decision model, so the whole flow runs with no API key.

Its answers are simple rules wearing an AI costume and its token counts are estimates
(about 4 characters per token). Use it to test wiring, fallbacks, and metering.
Efficacy and cost numbers only mean something once the real client is plugged in.
"""
from __future__ import annotations

from .base import Answer, DecisionResult, Kind, Question, Usage


def estimate_tokens(text: str) -> int:
    return max(1, len(text) // 4)


def _fraud_probability(facts: dict) -> float:
    p = 0.03
    if facts.get("ip_country") and facts.get("ip_country") != facts.get("billing_country"):
        p += 0.35
    if int(facts.get("attempts_last_hour", 0)) >= 3:
        p += 0.30
    if int(facts.get("account_age_days", 0)) < 7 and int(facts.get("order_value_cents", 0)) > 50_000:
        p += 0.25
    if facts.get("channel") == "agent" and not facts.get("human_present", True):
        p += 0.10
    return min(p, 0.99)


def _answer(name: str, question: Question, facts: dict) -> Answer:
    if name == "fraudulent":
        p = _fraud_probability(facts)
        return Answer(p >= 0.5, abs(p - 0.5) * 2, {"true": p, "false": 1 - p})
    if name == "fraud_action":
        p = _fraud_probability(facts)
        value = "decline" if p >= 0.7 else "review" if p >= 0.4 else "approve"
        return Answer(value, 0.9, {value: 0.9})
    if name == "address_plausible":
        ok = int(facts.get("order_count", 0)) > 0
        return Answer(ok, 0.8, {"true": 0.9 if ok else 0.1})
    if name == "routing_class":
        tags = set(facts.get("tags", []))
        value = "special_handling" if tags & {"fragile", "hazmat"} else "standard"
        return Answer(value, 0.9, {value: 0.9})
    if name == "email_variant":
        if "subscription" in facts.get("tags", []):
            value = "subscription"
        elif int(facts.get("order_count", 0)) == 0:
            value = "first_order"
        else:
            value = "standard"
        return Answer(value, 0.9, {value: 0.9})
    if name.startswith("rec:"):
        # Deterministic pseudo-score in [0, 4] so re-ranking visibly changes the order.
        sku = name.split(":", 1)[1]
        return Answer(float(sum(map(ord, sku)) % 5), 0.7)
    # Unknown question: answer with low confidence so the caller falls back to rules.
    if question.kind is Kind.NOUL:
        return Answer(False, 0.0)
    if question.kind is Kind.CHOICE:
        return Answer(next(iter(question.criteria)), 0.0)
    return Answer(0.0, 0.0)


class StubDecisionClient:
    name = "stub"

    def ask(self, state: str | dict, questions: dict[str, Question], facts: dict | None = None) -> DecisionResult:
        facts = facts or {}
        answers = {name: _answer(name, q, facts) for name, q in questions.items()}
        tokens = estimate_tokens(str(state)) + sum(
            estimate_tokens(q.instructions + str(q.criteria)) for q in questions.values()
        )
        return DecisionResult(answers=answers, usage=Usage(input_tokens=tokens), source=self.name)
