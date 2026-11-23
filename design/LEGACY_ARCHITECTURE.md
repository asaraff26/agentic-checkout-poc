# Prior legacy Version (Version A): legacy human checkout

The current (legacy) setup that the POC starts from: one kind of customer, a person on the web or app clicking Buy. Every step is plain code and fixed rules. There is no AI and no agent front door.

This is the baseline the other versions are measured against. For the target design (two front doors, AI decision steps) see [ARCHITECTURE.md](ARCHITECTURE.md).

In the POC, Version A runs on the same checkout core as Version B with the decision layer switched off (`CHECKOUT_VERSION=A`), so the code mapping in ARCHITECTURE.md applies.

## Components

```mermaid
flowchart LR
    shopper["Shopper<br/>(web / app)"]

    subgraph web["Web checkout"]
        h["Checkout endpoint<br/>POST /checkout"]
        page["Confirmation page"]
    end

    subgraph core["Checkout core (rules only)"]
        orch["Orchestrator<br/>step order, compensation,<br/>idempotency"]
        steps["Steps 1-8"]
        store["Order store<br/>in-memory cache,<br/>persistent later"]
    end

    subgraph svc["Services"]
        pay["Payments"]
        tax["Tax"]
        inv["Inventory"]
        ent["Entitlements"]
        ship["Shipping<br/>carrier, expected delivery date"]
        mail["Email"]
        rec["Recommender"]
        risk["External risk service<br/>e.g. LexisNexis ThreatMetrix"]
    end

    shopper --> h --> orch --> steps
    steps --> svc
    ship -. "expected delivery date" .-> mail
    orch --> store
    orch --> page --> shopper
```

The Order and the Order store are described in [ORDER_MODEL.md](ORDER_MODEL.md).

## Checkout flow

Every box is in code implemented as a single or multiple services. The rule each step applies is written in the box.

```mermaid
flowchart TD
    s1["1 Checkout<br/>validate cart → order draft"]
    s2["2 Eligibility + fraud rules<br/>token present, order limit,<br/>risk score from fixed signals"]
    v{"Risk score"}
    s3["3 Tax + address<br/>tax engine; postal code match,<br/>repeat customer passes if unsure"]
    s4["4 Charge<br/>exactly once (idempotency key)"]
    s5["5 Entitlements + subscription"]
    s6["6 Routing, inventory + shipment<br/>fragile / hazmat → special handling,<br/>else default warehouse;<br/>shipping service books carrier,<br/>returns expected delivery date"]
    ok(["Order confirmed"])
    s7["7 Confirmation email<br/>standard template,<br/>includes expected delivery date"]
    s8["8 Recommendations<br/>recommender's own order, top 4"]

    declined(["Declined"])
    ext["External risk check<br/>e.g. LexisNexis ThreatMetrix"]
    failed(["Failed, no money moved"])
    refunded(["Refunded<br/>order-cancelled email sent"])

    s1 --> s2 --> v
    v -- "under 40: approve" --> s3
    v -- "40 to 69: check" --> ext
    ext -- pass --> s3
    ext -- "fail or unavailable" --> declined
    v -- "70+: decline" --> declined
    s1 -. fails .-> declined
    s2 -. fails .-> declined
    s3 --> s4 --> s5 --> s6 --> ok
    s3 -. fails .-> failed
    s4 -. fails .-> failed
    s5 -. "fails: refund step 4" .-> refunded
    s6 -. "fails: revoke step 5, refund step 4" .-> refunded
    ok --> s7 --> s8
```

Fraud risk score (step 2), from the POC's baseline rules:

| Signal | Points |
|---|---|
| IP country differs from billing country | +40 |
| 3 or more attempts in the last hour | +40 |
| Account under 7 days old and order over $500 | +30 |

| Score | Decision |
|---|---|
| Under 40 | Approve |
| 40 to 69 | Unclear: ask the external risk service (e.g. LexisNexis ThreatMetrix) about this shopper and transaction. Pass → approve; fail → decline |
| 70 or more | Decline |

There is no human review. If the external risk service does not answer in time or returns an error, the order is declined (no money has moved yet). In the POC the external service is a stub that returns pass or fail.

Steps 1-6 are the critical path. Steps 7-8 run only after the order is confirmed and never roll it back.

The shipping service is called in step 6, once the warehouse is chosen: it books the carrier and returns the expected delivery date, which the confirmation email (step 7) and the confirmation page show. If the shipment cannot be booked, step 6 fails and the order is refunded like any other step 6 failure.

Any error after the card is charged (step 5, step 6, or the process stopping) ends in a full refund and an "order cancelled" email to the shopper. See [ORDER_MODEL.md](ORDER_MODEL.md#errors-after-the-charge-refund-and-email).

## What a shopper sees

```mermaid
sequenceDiagram
    participant S as Shopper (browser)
    participant W as Web checkout
    participant C as Checkout core
    participant Sh as Shipping service
    S->>W: Buy (cart, address, card token)
    W->>C: CheckoutRequest(channel=human)
    C->>C: steps 1-5 (rules)
    C->>Sh: step 6: book shipment (warehouse, address)
    Sh-->>C: carrier + expected delivery date
    alt confirmed
        C->>C: step 7: email with expected delivery date
        C->>C: step 8: recommendations
        C-->>W: order confirmed
        W-->>S: confirmation page with delivery date and recommendations
    else declined, failed or refunded
        C-->>W: order status + reason
        W-->>S: page with the reason
    end
```

## Tests

- [LEG-HP-01: happy path](tests/LEGACY_HAPPY_PATH.md)

## What changes in the target design

| | Version A (legacy) | Target (Versions B and D) |
|---|---|---|
| Customers | People only | People and AI shopping agents |
| Proof of permission | Session + card checks | Plus signed AP2 mandates for agents |
| Judgment steps (2, 6, 7, 8) | Fixed rules | AI decision tasks, with these rules as the fallback |
| Unclear addresses (step 3) | Repeat customer passes | Address lookup API (no AI) |
| Recommendations | Shown on a page | Page for people, structured data for agents |
| Token cost | None | Measured per order |
