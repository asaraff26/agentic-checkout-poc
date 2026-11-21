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
    s3["3 Tax + address<br/>AI: ambiguous address only"]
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
    class s2,s3,s6,s7,s8 aiStep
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
