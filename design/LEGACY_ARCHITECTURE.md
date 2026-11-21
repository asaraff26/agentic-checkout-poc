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
    end

    subgraph svc["Services"]
        pay["Payments"]
        tax["Tax"]
        inv["Inventory"]
        ent["Entitlements"]
        ship["Shipping<br/>carrier, expected delivery date"]
        mail["Email"]
        rec["Recommender"]
    end

    shopper --> h --> orch --> steps
    steps --> svc
    ship -. "expected delivery date" .-> mail
    orch --> page --> shopper
```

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
    review(["Held for review"])
    failed(["Failed, no money moved"])
    refunded(["Refunded"])

    s1 --> s2 --> v
    v -- "under 40: approve" --> s3
    v -- "40 to 69: review" --> review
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

Steps 1-6 are the critical path. Steps 7-8 run only after the order is confirmed and never roll it back.

The shipping service is called in step 6, once the warehouse is chosen: it books the carrier and returns the expected delivery date, which the confirmation email (step 7) and the confirmation page show. If the shipment cannot be booked, step 6 fails and the order is refunded like any other step 6 failure.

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
    else declined, held, failed or refunded
        C-->>W: order status + reason
        W-->>S: error or "we're reviewing your order"
    end
```

## Tests

- [LEG-HP-01: happy path](tests/LEGACY_HAPPY_PATH.md)

## What changes in the target design

| | Version A (legacy) | Target (Versions B and D) |
|---|---|---|
| Customers | People only | People and AI shopping agents |
| Proof of permission | Session + card checks | Plus signed AP2 mandates for agents |
| Judgment steps (2, 3, 6, 7, 8) | Fixed rules | AI decision tasks, with these rules as the fallback |
| Recommendations | Shown on a page | Page for people, structured data for agents |
| Token cost | None | Measured per order |
