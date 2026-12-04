# Fraud decision (step 2, version B): working draft

Draft, not yet adopted. When it's settled, it moves into [ARCHITECTURE.md](ARCHITECTURE.md) and the code.
Test case: [tests/FRAUD_AI_APPROVE.md](tests/FRAUD_AI_APPROVE.md) (B-FR-01).

## The idea in one line

Jev answers "how likely is this fraud?" as probabilities. Our code turns the probability into a verdict:

| Probability | Verdict | Next |
|---|---|---|
| < 0.3 | approve | step 3 |
| 0.3 to 0.7 | unclear | external risk check |
| ≥ 0.7 | decline | declined |

On a Jev timeout or error, the rules verdict (version A) is used.

## What changes from the code today

- **Drop `fraud_action`** (the Choice that made Jev pick approve, review or decline). Code owns the decision.
- **Send Jev more than the rules see**, as a JSON object: buyer (name, username, email, account age, order count), billing and shipping address, cart lines, signals, channel.
- **Ask five yes/no questions (Nouls)** in one request (below).

## The five questions

All Nouls. "True" means risky. All five are asked in one request; they run in parallel.

| ID | Question |
|---|---|
| `fraudulent` | This order is being placed with a stolen card or a taken-over account, not by the account owner. |
| `identity_mismatch` | The buyer's name, username, email and addresses look like they belong to different people or to a made-up identity. |
| `resale_cart` | The cart looks like fraud for resale: several high-value, easy-to-resell items, or multiples of the same one. |
| `address_risk` | The shipping address differs from billing in a suspicious way, such as a freight forwarder or a distant address on a first order. |
| `agent_off_intent` | For an order placed by an AI agent under a mandate, the cart does not fit what the mandate says it is for. Answer false for human orders. |

The exact wording, including the true/false criteria, is in the smoke-test script, copied below.

## First live run (2026-12-04, jev-1.14.0)

| Order | `fraudulent` | `identity_mismatch` | `resale_cart` | `address_risk` | Latency | Input tokens |
|---|---|---|---|---|---|---|
| B-FR-01 traveler | 0.51 to 0.52 | 0.09 | 0.04 to 0.05 | 0.03 | 81 to 190 ms | 872 |
| Clear fraud (4 laptops to a freight forwarder, new throwaway account) | 0.71 to 0.75 | 0.85 | 0.73 to 0.74 | 0.88 | 78 to 93 ms | 909 |

What it shows:
- The call works, and is fast enough for step 2 (budget about 300 ms).
- The three specific questions separate the two orders clearly. The overall `fraudulent` question does not: it puts the honest traveler at 0.52 (unclear), so B-FR-01 would fail.

## Middle-band run (2026-12-04, jev-1.14.0, two runs each)

Looking for an order for B-FR-02 that lands between 0.3 and 0.7:

| Order | `identity_mismatch` | `resale_cart` | `address_risk` | Gate result |
|---|---|---|---|---|
| A: 20-day account, 1 laptop + case shipped to another state (used for B-FR-02) | 0.24 to 0.25 | 0.08 | **0.61 to 0.62** | external check |
| B: 200-day account, 2 laptops shipped to another state | 0.13 to 0.14 | **0.40 to 0.42** | 0.34 to 0.38 | external check |
| C: 10-day account, 2 laptops shipped home | 0.15 | **0.32 to 0.36** | 0.02 | external check (just) |

Order B is the "gift buyer" worry from decision 1 below: two laptops scored 0.40 on `resale_cart`, so it went to the check, not to a decline.

## Open decisions

1. ~~Which answer drives the verdict?~~ **Decided (2026-12-04): any one question fails.** The gate questions are `identity_mismatch`, `resale_cart`, `address_risk`, plus `agent_off_intent` for agent orders only. Any of them ≥ 0.7 → decline; otherwise any in 0.3 to 0.7 → external check; all < 0.3 → approve. `fraudulent` is logged but does not gate (it put the honest traveler at 0.52). On the run above: traveler 0.09 → approve, clear fraud 0.88 → decline. Check in the eval: one high answer alone (e.g. a real buyer of two laptops as gifts) may decline too often; if so, a single high answer goes to the external check instead.
2. **Labeled eval set: in progress (D-027).** Built a few cases at a time in [evals/FRAUD_EVAL_SET.md](evals/FRAUD_EVAL_SET.md) rather than about 200 at once. Tune wording and thresholds only once it has enough cases.
3. ~~How far can AI override the rules?~~ **Decided (D-026): AI decides alone.** The rules verdict is logged and used only on timeout or error. "At most one band" and "AI can only add risk" are recorded as fallbacks if the eval shows a need.
4. ~~Privacy~~ **Deferred (D-028).** Buyer details go to Jev as-is; fine for synthetic data, a production concern, not a priority for the prototype.

## Smoke-test script

Run from `python/` with the venv active and `TYPESAFE_API_KEY` in `python/.env`:

```python
"""Smoke test: B-FR-01 state and a clear-fraud contrast, sent to live Jev with the proposed step 2 Nouls."""
import json
import time

from agentic_checkout.decisions.base import Kind, Question
from agentic_checkout.decisions.jev import JevDecisionClient

Q = {
    "fraudulent": Question(Kind.NOUL,
        "This order is being placed with a stolen card or a taken-over account, not by the account owner.",
        {"true": "The evidence points to fraud: identity, cart, addresses or signals do not fit a genuine purchase by this buyer.",
         "false": "The order fits a normal purchase by the account owner; any single odd signal has an innocent explanation."}),
    "identity_mismatch": Question(Kind.NOUL,
        "The buyer's name, username, email and addresses look like they belong to different people or to a made-up identity.",
        {"true": "They do not fit together, or look random or throwaway.", "false": "They plausibly belong to one real person."}),
    "resale_cart": Question(Kind.NOUL,
        "The cart looks like fraud for resale: several high-value, easy-to-resell items, or multiples of the same one.",
        {"true": "Matches a resale pattern.", "false": "Looks like an ordinary personal purchase."}),
    "address_risk": Question(Kind.NOUL,
        "The shipping address differs from billing in a suspicious way, such as a freight forwarder or a distant address on a first order.",
        {"true": "Suspicious shipping destination.", "false": "Shipping is the billing address or an ordinary alternative."}),
    "agent_off_intent": Question(Kind.NOUL,
        "For an order placed by an AI agent under a mandate, the cart does not fit what the mandate says it is for. Answer false for human orders.",
        {"true": "Agent order whose cart is outside the mandate's purpose.", "false": "Human order, or the cart fits the mandate."}),
}

home = {"line1": "1 Main St", "city": "Naperville", "region": "IL", "postal_code": "60540", "country": "US"}
B_FR_01 = {
    "buyer": {"name": "Priya Raman", "username": "praman", "email": "priya.raman@example.com",
              "account_age_days": 400, "order_count": 3},
    "billing_address": home, "shipping_address": home,
    "cart": [{"sku": "SKU-TEE", "name": "T-shirt", "unit_price_cents": 2500, "quantity": 1, "tags": []}],
    "signals": {"ip_country": "FR", "attempts_last_hour": 0},
    "channel": "human",
}
FRAUD = {
    "buyer": {"name": "John Smith", "username": "xk7q2v9", "email": "qz8811kdfa@mailinator.com",
              "account_age_days": 1, "order_count": 0},
    "billing_address": home,
    "shipping_address": {"line1": "8400 NW 25th St, Unit 100, Ref #QZ8811", "city": "Doral", "region": "FL",
                         "postal_code": "33198", "country": "US"},
    "cart": [{"sku": "SKU-LAPTOP", "name": "Laptop 14in", "unit_price_cents": 129900, "quantity": 4, "tags": []}],
    "signals": {"ip_country": "US", "attempts_last_hour": 1},
    "channel": "human",
}

client = JevDecisionClient(timeout_s=10.0)  # generous for the first live call; the step budget comes later
print("model:", client.model)
for label, state in (("B-FR-01 traveler", B_FR_01), ("contrast: clear fraud", FRAUD)):
    for run in range(2):
        t0 = time.perf_counter()
        r = client.ask(state, Q)
        ms = (time.perf_counter() - t0) * 1000
        ps = {k: round(a.probabilities["true"], 3) for k, a in r.answers.items()}
        print(f"{label} run {run + 1}: {ms:.0f} ms, tokens in={r.usage.input_tokens} out={r.usage.output_tokens}")
        print("   ", json.dumps(ps))
```
