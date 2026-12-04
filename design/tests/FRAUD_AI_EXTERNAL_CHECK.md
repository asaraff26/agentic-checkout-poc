# Test B-FR-02: AI is unsure about a gift shipment, so the external risk check decides

Design-level test case for the version B fraud decision in step 2 ([FRAUD_DECISION_DRAFT.md](../FRAUD_DECISION_DRAFT.md), D-020, D-021). It states what a correct implementation must do; code-level tests are generated from it later.

**Scope:** the middle band. One gate question lands between 0.3 and 0.7 and none reaches 0.7, so step 2 calls the external risk check (D-011). Here the check passes and the order continues. The rules alone would have approved this order without a check: the AI is more careful than the rules.

## Scenario

```gherkin
Feature: Fraud decision in step 2 (Version B)

  Scenario: B-FR-02 new-ish shopper sends a laptop to another state
    Given the checkout runs as Version B with the Jev decision backend
    And the external risk check is the test stub, set to answer "pass"
    And a shopper "cus_2", "Jordan Lee", username "jordanl", email "jlee.deals2026@gmail.com",
        with 1 earlier order and an account 20 days old
    And their billing address is "1 Main St, Naperville, IL 60540, US"
    And their shipping address is "455 Oak Ave Apt 3B, Austin, TX 78701, US"
    And a tokenized card "tok_test_2"
    And the request comes from IP country "US" with 1 checkout attempt in the last hour
    And the cart holds:
      | sku        | name        | unit price | qty | tags |
      | SKU-LAPTOP | Laptop      | $1,299.00  | 1   |      |
      | SKU-CASE   | Laptop case | $39.00     | 1   |      |
    And all items are in stock
    When the shopper clicks Buy on the web portal's checkout page
    Then the rules verdict is "approve" with risk score 0
    And Jev's highest gate answer is "address_risk", between 0.4 and 0.7
    And no gate answer is 0.7 or more
    And step 2 calls the external risk check exactly once
    And the external risk check answers "pass"
    And the order continues to step 3 and ends "confirmed"
    And the card is charged exactly once for $1,421.62
```

## Expected result in step 2

| Item | Expected | Why |
|---|---|---|
| Hard checks | Pass | Token present; $1,338.00 under the $5,000 order limit; human channel, so no mandate |
| Rules verdict (computed, not used) | Score **0**, verdict **approve** | IP country = billing country; 1 attempt; account is 20 days old, so the new-account rule (under 7 days) doesn't fire |
| `address_risk` | **0.4 to 0.7** | Ships a laptop to a different state from billing on a young account. Could be a gift, could be fraud |
| `identity_mismatch`, `resale_cart` | Each **< 0.3** | Name, username and email fit together; one laptop and a case is a personal purchase |
| `agent_off_intent` | Asked but **ignored** | Human channel |
| `fraudulent` | Logged, **not used** | Doesn't gate (D-021) |
| Step 2 verdict | **external check** | Highest gate answer is in 0.3 to 0.7, and none is 0.7 or more |
| External risk check | Called **once**, answers **pass** | Test stub, set to pass |
| Next step | Step 3 (tax + address) | Pass means continue (D-011) |

Live run on 2026-12-04 (jev-1.14.0, two runs): `address_risk` 0.61 and 0.62; `identity_mismatch` 0.24 and 0.25; `resale_cart` 0.08; `fraudulent` 0.30. Latency 86 to 205 ms.

## Rest of the order

- Subtotal **$1,338.00**.
- Tax at the TX rate of 6.25%: $83.625, rounded down (D-025) to **$83.62**. Total **$1,421.62**. This exact half cent is why D-025 exists: the two implementations used to round it differently.
- Address check: postal codes differ, same country, so "ambiguous". Per D-015 that goes to the address lookup API; the stand-in passes it because the shopper has an earlier order.
- No entitlement; routing standard; status **confirmed**.

## The external risk check stub

The external risk service isn't in the code yet (the orchestrator still holds "review" orders for a human, which D-011 removed). Tests need a stand-in with the same contract as the real service:

| Stub setting | Answer | Step 2 result |
|---|---|---|
| `pass` | pass | continue to step 3 |
| `fail` | fail | declined, no charge |
| `unavailable` | no answer (timeout or error) | declined, no charge |

The stub records each call (order ID and the reason it was called, here `address_risk`) so tests can check it was called once.

## Must also be true

- **Exactly one decision call** in step 2, with all five questions in one request.
- **Audit trail for step 2** records: AI used, source `jev`, the model version, every question's probability, which gate question sent the order to the check (`address_risk`), the rules verdict (`approve`), the external check's answer (`pass`), and input tokens.
- **No fallback:** Jev answered within the step's time budget.

## Test data notes

- Against the offline stub, the stub must return `address_risk` in 0.4 to 0.7 for this order and the other gate questions below 0.3. It doesn't today (it doesn't know the new questions).
- Against live Jev, the test asserts only the band, not exact values.

## Related tests to add

- B-FR-02b: same order, external check answers `fail` → declined, no charge.
- B-FR-02c: same order, external check `unavailable` → declined, no charge.
- B-FR-02d: two laptops to the same out-of-state address on an older account. In a live run, `resale_cart` was 0.40 to 0.42: the OR gate sent it to the check, not to a decline, which is the behavior D-021 wanted for gift buyers.
