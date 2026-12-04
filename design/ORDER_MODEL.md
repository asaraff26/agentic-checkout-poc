# Order model and Order store

What an Order holds, how its status moves, and where it is kept. Applies to both the legacy setup ([LEGACY_ARCHITECTURE.md](LEGACY_ARCHITECTURE.md)) and the target design ([ARCHITECTURE.md](ARCHITECTURE.md)).

**Storage for now:** an in-memory cache. **Later:** the same cache saved to a persistent store. The rest of the checkout only talks to the Order store interface, so swapping the storage behind it changes nothing else.

## What an Order holds

Money is always integer cents. Card details are never stored, only the payment token.

```mermaid
erDiagram
    ORDER ||--|{ ORDER_LINE : contains
    ORDER }o--|| CUSTOMER : "placed by"
    ORDER ||--|| ADDRESS : "ships to"
    ORDER ||--|| ADDRESS : "bills to"
    ORDER ||--|| PAYMENT : "paid with"
    ORDER ||--o| SHIPMENT : "fulfilled by"
    ORDER ||--|{ STEP_RECORD : "audit trail"

    ORDER {
        string id PK "ord_..."
        string idempotency_key UK "one order per key"
        string channel "human (web portal) or agent"
        string status "Draft, Charged, Confirmed, ... (see lifecycle)"
        string failure_reason
        int subtotal_cents
        int tax_cents
        int total_cents
        string fraud_verdict "approve, check, decline"
        string external_risk_result "pass, fail, unavailable; only when checked"
        string charge_id "set by step 4"
        string routing_class "set by step 6"
        string warehouse "set by step 6"
        string email_template "set by step 7"
        string refund_id "set when a charge is refunded"
        datetime cancelled_at "set when the order is refunded"
        datetime cancellation_email_sent_at "proof the order-cancelled email went out"
        string recommendations "list of SKUs, set by step 8"
        datetime created_at
        datetime updated_at
        int version "bumped on every save"
    }
    ORDER_LINE {
        string sku
        string name
        int unit_price_cents
        int quantity
        string tags "subscription, fragile, hazmat"
    }
    CUSTOMER {
        string id PK
        string email
        string name
        string username
        int order_count
        int account_age_days
    }
    ADDRESS {
        string line1
        string city
        string region
        string postal_code
        string country
    }
    PAYMENT {
        string token "tokenized card only"
        string last4
    }
    SHIPMENT {
        string carrier
        string tracking_id
        date expected_delivery_date "shown in email and on the page"
    }
    STEP_RECORD {
        int seq
        string step "1_checkout ... 8_recommendations"
        string outcome "ok, failed, skipped"
        string note
        float latency_ms
        boolean ai_used "always false in the legacy setup"
        int tokens_in
        int tokens_out
    }
```

Entitlements granted in step 5 are kept as a list of SKUs on the order. Fields an agent order adds in the target design (the AP2 mandate and its checks) are left out here until the agent door is designed in detail.

## Order status lifecycle

```mermaid
stateDiagram-v2
    [*] --> Draft: step 1 creates the order
    Draft --> Declined: step 1 or 2 fails, risk score 70+, or external risk check fails
    Draft --> Failed: step 3 or 4 fails (no money moved)
    Draft --> Charged: step 4 succeeds (saved before step 5)
    Charged --> Confirmed: steps 5 and 6 succeed
    Charged --> Refunded: any error after the charge, or the recovery job
    Confirmed --> Confirmed: steps 7 and 8 add email and recommendations
    Declined --> [*]
    Failed --> [*]
    Refunded --> [*]
    Confirmed --> [*]
```

Declined, Failed, Refunded and Confirmed are final. There is no human review: an unclear risk score (40 to 69) is settled straight away by the external risk check, so the order goes on to step 3 or ends as Declined.

**Charged** means money has moved but the order is not confirmed yet. It is saved the moment step 4 succeeds, so an order can never be left half-done without the store knowing a charge exists.

## Errors after the charge: refund and email

Decision: **any error once the card has been charged ends in a full refund and an "order cancelled" email to the shopper.** There is no partial completion and no silent failure.

| Situation | What happens |
|---|---|
| Step 5 fails | Refund the charge; status Refunded; send the order-cancelled email |
| Step 6 fails (stock-out, shipment can't be booked, any other error) | Revoke step 5's entitlements, cancel any booked shipment, refund the charge; status Refunded; send the order-cancelled email |
| The process stops (crash, restart) while an order is Charged | The recovery job finds it and does the same as a step 6 failure |

**Order-cancelled email:** the shopper's written proof that the order was cancelled and that they were not charged in the end. It is sent only after the refund succeeds, and goes to the human shopper on both front doors. It states:

- that the order is **cancelled**, with the order ID and the date and time of cancellation;
- the items that were ordered;
- the amount charged and the same amount **refunded**, with the refund reference and the card's last 4 digits;
- that nothing will ship and any plan or subscription from the order is not active;
- how to contact support, quoting the order ID.

The order keeps a record that this email was sent (when, and to which address), so support can confirm it later.

**Recovery job:** runs **every 5 minutes** and looks for orders that have been in Charged for **more than 5 minutes**. For each one it revokes entitlements, cancels any shipment, refunds the charge, sets the status to Refunded and sends the order-cancelled email. Each action is safe to repeat, so a job that stops halfway can simply run again. In the in-memory phase a crash also loses the order itself, so the job only becomes useful once the store is persistent; the design includes it now so the Charged status is in place from the start.

**Errors before the charge** (steps 1 to 4) move no money, so there is nothing to refund. The shopper sees the reason on the page straight away, and no email is sent.

## Order store

```mermaid
flowchart LR
    orch["Orchestrator"]

    subgraph store["Order store (interface)"]
        api["save · get by id ·<br/>find by idempotency key"]
    end

    mem["In-memory cache<br/>(now)"]
    db[("Persistent store<br/>(later)")]

    orch --> api
    api --> mem
    mem -. "write-through, later" .-> db
```

### Operations

| Operation | Used when | Notes |
|---|---|---|
| `find_by_idempotency_key(key)` | Before step 1 | If an order already exists for the key, return it and run nothing (no second charge) |
| `save(order)` | After step 1, then after every step | Saves the whole order; bumps `version` and `updated_at` |
| `get(order_id)` | Confirmation page, support lookups | Returns the latest saved version |

### When the order is saved

| Moment | What is saved |
|---|---|
| Step 1 succeeds | New order, status Draft, lines, customer, addresses, payment token, subtotal |
| Step 4 succeeds | Status Charged and the `charge_id`, saved before step 5 starts |
| Each of steps 2 to 8 | The fields that step sets, plus its audit record |
| A failure path ends the order | Final status and the failure reason |
| Steps 7 and 8 | Email template and recommendations (the status stays Confirmed) |

### In-memory cache (now)

- Two maps: order ID → order, and idempotency key → order ID.
- One process only; everything is lost on restart. That is acceptable for the POC.
- Saves for one order happen one at a time (the orchestrator runs one order's steps in sequence).

### Persistent store (later)

- Same interface; the in-memory cache becomes a write-through cache in front of it, so every save also reaches the persistent store before the step is considered done.
- `version` is used for optimistic locking: a save with a stale version is rejected.
- The persistent technology is not chosen yet.
- **Cache retention: 24 hours.** An order stays in the in-memory cache for 24 hours after its last save. After that it is dropped from the cache and read from the persistent store when needed (for example a support lookup).
