# agentic-checkout: Python

POC: converting an 8-step e-commerce checkout to an agentic checkout, and measuring what the AI costs in tokens. Python implementation; the Java one is in `../java`.

Status: **skeleton**. The flow runs end to end with in-memory stand-ins and an offline decision stub. No real payments, no real customer data, no real model yet.

## What this POC answers

For each step of a checkout, does AI earn its place, and what does it cost per order? It compares:

| Version | What it is | State |
|---|---|---|
| A | Baseline: the 8 steps as plain code, no AI | Runs |
| B | Same deterministic orchestrator, AI only as typed decision tasks at the judgment points | Runs (offline stub by default; Jev client run live on the fraud and recommendation questions) |
| C | A full LLM agent drives the whole checkout | Placeholder (`full_agent.py`) |
| D | Agent front door: an AI shopping agent checks out over ACP sessions with AP2 mandates | Runs (simplified protocol shapes) |

## The workflow

| # | Step | AI in version B | Module |
|---|---|---|---|
| 1 | Checkout: cart to order draft | None. Front door decided by channel | `steps/s1_checkout.py` |
| 2 | Payment eligibility + fraud | Fraud risk (hard checks and mandate checks stay code) | `steps/s2_fraud.py` |
| 3 | Tax + address verification | Ambiguous address only | `steps/s3_tax_address.py` |
| 4 | Charge the card | None. Idempotent, exactly once | `steps/s4_charge.py` |
| 5 | Entitlements + subscription | None | `steps/s5_entitlements.py` |
| 6 | Warehouse routing + inventory | Routing exceptions only | `steps/s6_fulfillment.py` |
| 7 | Confirmation email | Template variant | `steps/s7_email.py` |
| 8 | Recommendations | Re-rank the recommender's shortlist | `steps/s8_recommendations.py` |

Steps 1-6 are the critical path. A failure after the charge is compensated (refund, revoke entitlements). Steps 7-8 never roll the order back. Every AI call has a rules fallback (error, timeout, or low confidence).

## Architecture

Diagrams (components, checkout flow, agent front door): [design/ARCHITECTURE.md](../design/ARCHITECTURE.md).

## Layout

```
src/agentic_checkout/
  orchestrator.py        the deterministic core: order of steps, compensation, idempotency
  steps/                 one module per step
  decisions/             decision-task contract, offline stub, Jev client
  frontdoor/human.py     POST /checkout
  frontdoor/agent_acp.py /checkout_sessions (create, update, retrieve, complete, cancel)
  frontdoor/web_shop.py  local shop: page at /, /api/cart, /api/checkout (page is ../web/shop.html)
  cart.py                cart and order store interfaces, in-memory stores
  aws_store.py           DynamoDB stores (STORE_BACKEND=dynamodb, for the AWS Emulator)
  frontdoor/ap2.py       mandate checks (signature, merchant, amount, expiry)
  services.py            in-memory payment, tax, inventory, entitlements, email, recommender
  synthetic.py           synthetic orders with labeled fraud
  simulate.py            runs orders and prints the scorecard
  full_agent.py          version C placeholder
tests/
```

## Setup

```bash
python -m venv .venv && source .venv/bin/activate
pip install -e ".[dev]"
pytest
```

## Usage

Scorecard over synthetic orders:

```bash
python -m agentic_checkout.simulate --orders 500 --version B
python -m agentic_checkout.simulate --orders 500 --version A
```

HTTP API and local shop (shop page at http://127.0.0.1:8000/, interactive docs at http://127.0.0.1:8000/docs; see [design/LOCAL_SHOP.md](../design/LOCAL_SHOP.md)):

```bash
uvicorn agentic_checkout.app:app --reload
# Windows browser with the app in WSL: add --host 0.0.0.0
```

Local shop on DynamoDB in the [AWS Emulator](https://docs.aws.amazon.com/emulator/latest/userguide/getting-started.html) instead of memory:

```bash
pip install -e ".[dev,aws]"
aws-emulator --telemetry off &               # or in its own terminal
source ../scripts/aws-emulator-env.sh        # sets the AWS variables and STORE_BACKEND=dynamodb
uvicorn agentic_checkout.app:app
pytest tests/test_aws_emulator.py            # skipped when the emulator is not configured
```

Configuration is by environment variable; see `.env.example`. At startup the app also loads `python/.env` (copy `.env.example`; it's gitignored), and a variable already set in the shell wins. To use Jev instead of the stub: `pip install -e ".[jev]"`, then set `DECISION_BACKEND=jev` and `TYPESAFE_API_KEY` in `.env`. Tests build their settings in code, so they always use the stub.

## Measuring efficacy and tokens

Every step appends a `StepRecord` to `Order.trace`: outcome, whether AI was used, whether it fell back to rules, tokens in and out, latency. The scorecard reports confirmed rate, share held for review, fraud precision and recall against the synthetic labels, tokens and cost per order, AI calls and fallbacks per step, and the agent vs. human share.

With the stub backend the token counts are estimates and the "AI" answers are rules, so the efficacy and cost numbers are placeholders until a real model is plugged in.

## Limits and next steps

1. Regenerate the steps from the current design: the fraud gate (D-021) with the external risk check (D-011) in place of human review, and the address lookup API for step 3. See "Where the code is behind the design" in the top-level README.
2. Replace the fake payment gateway with a processor's test mode (test cards only).
3. Align `agent_acp.py` with the ACP spec snapshot being targeted, and `ap2.py` with real AP2 mandates (verifiable credentials, Payment Mandate on the charge).
4. Async email retry; parallel routing and inventory.
5. Build version C (an agent running all eight steps inside a harness of the existing code) on a small sample for the cost contrast.
6. Richer synthetic data and a held-out labeled fraud set.

## License

[MIT](../LICENSE).
