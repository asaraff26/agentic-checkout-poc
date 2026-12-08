# Architecture

This is the target design. For the legacy starting point (Version A: human checkout only, no AI) see [LEGACY_ARCHITECTURE.md](LEGACY_ARCHITECTURE.md).

One deterministic checkout core, two front doors. AI never decides what runs next; it only answers typed questions inside individual steps (version B), and every answer has a rules fallback.

## Components

```mermaid
flowchart LR
    human["Shopper<br/>(web / app)"]
    agent["AI shopping agent"]

    subgraph doors["Front doors"]
        h["Human door"]
        a["Agent door (ACP sessions)"]
        ap2["AP2 mandate checks"]
    end

    subgraph core["Checkout core (deterministic)"]
        orch["Orchestrator<br/>step order, compensation,<br/>idempotency"]
        steps["Steps 1-8"]
        store["Order store<br/>in-memory cache,<br/>persistent later"]
    end

    subgraph ai["Decision layer (version B)"]
        dc["DecisionClient"]
        stub["Stub (offline)"]
        jev["Jev (TypeSafe)"]
    end

    subgraph svc["Services (in-memory stand-ins)"]
        pay["Payments"]
        tax["Tax"]
        inv["Inventory"]
        ent["Entitlements"]
        ship["Shipping<br/>carrier, expected delivery date"]
        mail["Email"]
        rec["Recommender"]
        risk["External risk service<br/>e.g. LexisNexis ThreatMetrix"]
    end

    human --> h
    agent --> a
    a --> ap2
    h --> orch
    a --> orch
    orch --> steps
    orch --> store
    steps -. "typed questions" .-> dc
    dc --> stub
    dc --> jev
    steps --> svc
    steps -. "mandate check (step 2)" .-> ap2
```

The Order and the Order store are described in [ORDER_MODEL.md](ORDER_MODEL.md).

Where each box lives. Python paths are under `python/src/agentic_checkout/`; Java classes are under `java/src/main/java/io/github/asaraff26/checkout/`.

| Piece | Python | Java |
|---|---|---|
| Human door | `frontdoor/human.py` (HTTP) | `frontdoor/HumanFrontDoor` (plain class, no HTTP yet) |
| Agent door (ACP sessions) | `frontdoor/agent_acp.py` (HTTP) | `frontdoor/AcpSessions` (plain class, no HTTP yet) |
| AP2 mandate checks | `frontdoor/ap2.py` | `frontdoor/MandateVerifier` |
| Orchestrator | `orchestrator.py` | `CheckoutOrchestrator` |
| Steps 1-8 | `steps/s1_checkout.py` … `s8_recommendations.py` | `steps/S1Checkout` … `S8Recommendations` |
| Decision layer | `decisions/` (`base`, `stub`, `jev`) | `decisions/` (`DecisionClient`, `StubDecisionClient`, `JevDecisionClient` placeholder) |
| Services | `services.py` | `services/Services`, `services/Catalog` |
| Shipping service | not built yet | not built yet |
| Version C (full agent) | `full_agent.py` (placeholder) | `FullAgentCheckout` (placeholder) |

This doc is the source of truth. When it changes, both implementations change to match.

## Checkout flow

Solid boxes are code only. Boxes marked **AI** ask the decision layer in version B and fall back to rules on error, timeout or low confidence.

```mermaid
flowchart TD
    s1["1 Checkout<br/>cart → order draft"]
    s2["2 Eligibility + fraud<br/>hard checks + mandate · AI: fraud risk"]
    v{"Fraud verdict"}
    s3["3 Tax + address<br/>tax engine; unclear address:<br/>address lookup API"]
    s4["4 Charge<br/>exactly once (idempotency key)"]
    s5["5 Entitlements + subscription"]
    s6["6 Routing, inventory + shipment<br/>AI: routing exceptions only;<br/>shipping returns expected delivery date"]
    ok(["Order confirmed"])
    s7["7 Confirmation email<br/>includes expected delivery date<br/>AI: template variant"]
    s8["8 Recommendations<br/>AI: re-rank shortlist"]

    declined(["Declined"])
    ext["External risk check<br/>e.g. LexisNexis ThreatMetrix"]
    failed(["Failed, no money moved"])
    refunded(["Refunded<br/>order-cancelled email sent"])

    s1 --> s2 --> v
    v -- approve --> s3
    v -- "unclear: check" --> ext
    ext -- pass --> s3
    ext -- "fail or unavailable" --> declined
    v -- decline --> declined
    s1 -. fails .-> declined
    s2 -. fails .-> declined
    s3 --> s4 --> s5 --> s6 --> ok
    s3 -. fails .-> failed
    s4 -. fails .-> failed
    s5 -. "fails: refund step 4" .-> refunded
    s6 -. "fails: revoke step 5, refund step 4" .-> refunded
    ok --> s7 --> s8

    classDef aiStep fill:#EEEDFE,stroke:#534AB7,color:#26215C
    class s2,s6,s7,s8 aiStep
```

When the fraud check in step 2 is unclear, the external risk service (e.g. LexisNexis ThreatMetrix) decides: pass → continue, fail or no answer → decline. There is no human review.

Steps 1-6 are the critical path. Steps 7-8 run only after the order is confirmed and never roll it back.

Any error after the card is charged (step 5, step 6, or the process stopping) ends in a full refund and an "order cancelled" email to the shopper. See [ORDER_MODEL.md](ORDER_MODEL.md#errors-after-the-charge-refund-and-email).

## Agent front door (version D)

```mermaid
sequenceDiagram
    participant Agent as AI shopping agent
    participant ACP as Agent door (ACP)
    participant Core as Orchestrator
    Agent->>ACP: create session (items)
    ACP-->>Agent: authoritative cart (tax, totals)
    Agent->>ACP: update session (buyer, address)
    ACP-->>Agent: ready_for_payment + totals
    Note over Agent: user signs AP2 mandate on their device
    Agent->>ACP: complete (delegated token + mandate)
    ACP->>Core: CheckoutRequest(channel=agent)
    Core->>Core: steps 1-8 (mandate verified in step 2)
    Core-->>ACP: order
    ACP-->>Agent: order status + recommendations as data
```

The agent never computes prices; the merchant returns the full cart on every call. Replaying `complete` returns the same order without a second charge.

## AI candidates to evaluate

Not decided yet: a working list so ideas aren't lost. Each candidate is scored against the legacy rule it replaces (scorecard below) and kept only if it earns its place. The legacy rule stays as the fallback either way.

### Scorecard (applied to every candidate)

| Criterion | What is measured | Passes when |
|---|---|---|
| Accuracy | One offline eval per step: a labeled test set, run against both the AI and the legacy rule | AI beats the legacy rule by a set margin |
| Cost per task | Cost of the AI call for that step, rolled up to cost per order and projected to expected order volume | Below the value the step adds |
| Total cost | Token cost plus what the step needs around it: extra services it calls, guardrails, monitoring | Still below the value added. Tokens alone understate the real cost |
| Latency | Time the AI adds to the step | Within the step's budget: tight on the critical path (steps 2 and 6, and find savings if used), looser after confirmation (steps 7, 8) |
| Model choice | The smallest, cheapest model that passes the accuracy bar | Critical-path steps use fast models or the rule; off-path steps may use slower or batch models |
| Failure behavior | What happens on timeout, error or low confidence | Falls back to the legacy rule; no new error paths for the shopper |

Verdict per candidate: **adopt**, **hybrid** (AI for some cases, rule for the rest) or **reject**, with the reason written down. Reject is a valid outcome.

**Out of scope for this POC:** continuous evals after launch (re-running evals in production and comparing new models over time), production guardrails, and observability tooling. The POC uses a one-time offline eval per step. Because these costs are left out, the POC's cost figures are a lower bound on the real cost of AI.

### Candidates

| Where | Candidate | Notes |
|---|---|---|
| **Optional: find savings**, after step 1 and before step 3 | **Not pursued in Version B** (D-030); kept as an idea for later. Not a required step; included as an example of AI adding value the legacy flow can't. An agent looks for savings the shopper didn't ask for: calls a discount service for manufacturer coupons on items in the cart, and suggests using loyalty points that are about to expire | AI proposes; code checks each offer is valid and applies it. Must finish before tax (step 3) and the charge (step 4), and for agent orders stay within the AP2 mandate amount. The legacy flow only applies codes the shopper enters |
| 2 Fraud | **Hybrid (adopted).** AI fraud risk on top of the hard checks: narrow yes/no questions, an "any one fails" gate in code, the rules as fallback ([FRAUD_DECISION_DRAFT.md](FRAUD_DECISION_DRAFT.md)) | On the critical path, so tight latency budget |
| 3 Tax + address | **Leaning reject.** Unclear addresses go to an address lookup API (a deterministic check), which is likely enough without AI | Tax stays the tax engine. Kept on the list only to confirm the lookup covers the unclear cases |
| 4 Charge, 5 Entitlements | The charge and grants stay exact code; AI may decide *what* to apply beforehand (see find savings), such as proactively granting an entitlement that makes sense | Money movement and access must stay exact and auditable |
| 6 Routing + shipment | **Code.** AI for routing exceptions was considered; not pursued in Version B (D-030) | Default routing stays rules |
| 7 Email | **Code.** AI picking the template or writing a personal line was considered; not pursued in Version B (D-030) | Off the critical path |
| 8 Recommendations | **Likely hybrid.** The recommender proposes about 5 candidates and AI ranks them; AI is expected to help only for new shoppers and new products (no purchase history). The offline basket test still has to confirm it | Off the critical path, but runs on every order: keep the shortlist small |

### Version B verdict

AI earned a place in only a few cases, always as a hybrid with the legacy rules as the fallback: fraud (step 2), and likely recommendations (step 8) for new shoppers and products. Every other step is better served by rules and plain code, which are cheaper, faster and easier to audit. Version C tests the opposite approach: an agent runs all eight steps, with the existing code wrapped around it as its harness (D-030).
