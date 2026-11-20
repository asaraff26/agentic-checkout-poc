# agentic-checkout: Java

POC: converting an 8-step e-commerce checkout to an agentic checkout, and measuring what the AI costs in tokens. Java implementation; the Python one is in `../python`.

Status: **skeleton**. The checkout core runs end to end with in-memory stand-ins and an offline decision stub. No real payments, no real customer data, no real model yet, and no HTTP layer yet.

## What this POC answers

For each step of a checkout, does AI earn its place, and what does it cost per order? It compares:

| Version | What it is | State |
|---|---|---|
| A | Baseline: the 8 steps as plain code, no AI | Runs |
| B | Same deterministic orchestrator, AI only as typed decision tasks at the judgment points | Runs (offline stub; Jev client is a placeholder) |
| C | A full LLM agent drives the whole checkout | Placeholder (`FullAgentCheckout`) |
| D | Agent front door: an AI shopping agent checks out over ACP sessions with AP2 mandates | Runs as plain classes (simplified protocol shapes) |

## The workflow

| # | Step | AI in version B | Class |
|---|---|---|---|
| 1 | Checkout: cart to order draft | None. Front door decided by channel | `steps.S1Checkout` |
| 2 | Payment eligibility + fraud | Fraud risk (hard checks and mandate checks stay code) | `steps.S2Fraud` |
| 3 | Tax + address verification | Ambiguous address only | `steps.S3TaxAddress` |
| 4 | Charge the card | None. Idempotent, exactly once | `steps.S4Charge` |
| 5 | Entitlements + subscription | None | `steps.S5Entitlements` |
| 6 | Warehouse routing + inventory | Routing exceptions only | `steps.S6Fulfillment` |
| 7 | Confirmation email | Template variant | `steps.S7Email` |
| 8 | Recommendations | Re-rank the recommender's shortlist | `steps.S8Recommendations` |

Steps 1-6 are the critical path. A failure after the charge is compensated (refund, revoke entitlements). Steps 7-8 never roll the order back. Every AI call has a rules fallback (error, timeout, or low confidence).

## Architecture

Diagrams (components, checkout flow, agent front door): [design/ARCHITECTURE.md](../design/ARCHITECTURE.md).

## Layout

```
src/main/java/io/github/asaraff26/checkout/
  CheckoutOrchestrator   the deterministic core: order of steps, compensation, idempotency
  steps/                 one class per step, plus StepContext (AI calls, audit trail)
  decisions/             decision-task contract, offline stub, Jev placeholder
  frontdoor/             HumanFrontDoor, AcpSessions (create, update, get, complete, cancel), MandateVerifier (AP2)
  services/              in-memory payment, tax, inventory, entitlements, email, recommender; catalog
  domain/                records and enums
  Synthetic, Simulation  synthetic orders with labeled fraud; scorecard
  FullAgentCheckout      version C placeholder
src/test/java/...        CheckoutTest (JUnit 5)
```

The core has no runtime dependencies. Java 25, Maven.

## Setup

```bash
mvn test
```

## Usage

Scorecard over synthetic orders (arguments: number of orders, version):

```bash
mvn -q compile exec:java -Dexec.args="500 B"
mvn -q compile exec:java -Dexec.args="500 A"
```

Configuration is by environment variable; see `.env.example`.

## Measuring efficacy and tokens

Every step appends a `StepRecord` to `Order.trace`: outcome, whether AI was used, whether it fell back to rules, tokens in and out, latency. The scorecard reports confirmed rate, share held for review, fraud precision and recall against the synthetic labels, tokens and cost per order, AI calls and fallbacks per step, and the agent vs. human share.

With the stub backend the token counts are estimates and the "AI" answers are rules, so the efficacy and cost numbers are placeholders until a real model is plugged in.

## Limits and next steps

1. Add the HTTP layer: `POST /checkout` over `HumanFrontDoor` and `/checkout_sessions` over `AcpSessions` (Spring Boot or similar).
2. Implement `JevDecisionClient` (HTTP call, JSON mapping, short timeout).
3. Replace the fake payment gateway with a processor's test mode (test cards only).
4. Align `AcpSessions` with the ACP spec snapshot being targeted, and `MandateVerifier` with real AP2 mandates (verifiable credentials, Payment Mandate on the charge).
5. Human review queue for the "review" verdict; async email retry; parallel routing and inventory.
6. Build version C on a small sample for the cost contrast.

## License

TBD
