# Test B-FR-01: AI approves a traveling shopper the rules would send to the external check

Design-level test case for the version B fraud decision in step 2 ([ARCHITECTURE.md](../ARCHITECTURE.md)). It states what a correct implementation must do; code-level tests are generated from it later.

**Scope:** the low-risk band (fraud probability below 0.3). A returning shopper places an ordinary order while traveling abroad. The rules see an IP country that differs from the billing country and send the order to the external risk check. Jev sees the whole order, judges it low risk, and the order goes straight to step 3. This is the kind of case where AI should beat the rules: fewer paid external checks and less friction for real shoppers.

## Scenario

```gherkin
Feature: Fraud decision in step 2 (Version B)

  Scenario: B-FR-01 returning shopper orders a T-shirt while traveling abroad
    Given the checkout runs as Version B with the Jev decision backend
    And a returning online shopper "cus_1", "Priya Raman", email "priya.raman@example.com",
        with 3 earlier orders and an account 400 days old
    And their billing and shipping address is "1 Main St, Naperville, IL 60540, US"
    And a tokenized card "tok_test_1"
    And the request comes from IP country "FR" with 0 checkout attempts in the last hour
    And the cart holds:
      | sku     | name    | unit price | qty | tags |
      | SKU-TEE | T-shirt | $25.00     | 1   |      |
    And the item is in stock
    When the shopper clicks Buy on the web portal's checkout page
    Then the rules verdict is "review" with risk score 40
    And Jev returns a fraud probability below 0.3
    And the step 2 verdict is "approve"
    And the external risk check is not called
    And the order continues to step 3 and ends "confirmed"
    And the card is charged exactly once for $26.56
```

## Expected result in step 2

| Item | Expected | Why |
|---|---|---|
| Hard checks | Pass | Token present; $25.00 under the order limit; human channel, so no mandate |
| Rules verdict (computed, not used) | Score **40**, verdict **review** | IP country FR ≠ billing country US (+40). No other rule fires |
| State sent to Jev | A JSON object with buyer (name, email, account age, order count), billing and shipping address, cart lines, signals and channel | Jev needs more than the rules' inputs to judge the order differently |
| `fraudulent` (Noul) | Probability **< 0.3** | Long-standing account, name matches email, shipping = billing, one low-value item, no repeated attempts. The foreign IP alone is weak evidence |
| Other Nouls (`identity_mismatch`, `resale_cart`, `address_risk`) | Each **< 0.3** | Recorded as reasons; they don't drive the verdict |
| `agent_off_intent` | Asked but **ignored** | Human channel |
| Step 2 verdict | **approve** | Code maps p < 0.3 to approve |
| Next step | Step 3 (tax + address) | External risk check skipped |

## Rest of the order

Same as LEG-HP-01 from step 3 on, with this cart: tax **$1.56** (IL 6.25% of $25.00 = $1.5625, rounded down per D-025), total **$26.56**, no entitlement (no subscription item), routing standard, status **confirmed**.

## Must also be true

- **Exactly one decision call** in step 2, with all five questions in one request.
- **Audit trail for step 2** records: AI used, source `jev`, the model version (pinned, e.g. `jev-1.14.0`), the `fraudulent` probability, the rules verdict it overrode (`review`), and input tokens.
- **No fallback:** the answer came back within the step's time budget, so the rules verdict was not used.
- **External risk service** received no request.

## Test data notes

- `Customer` has no name field yet; this test needs one added (domain model, both implementations).
- Against the offline stub, the stub must return p < 0.3 for this order. Today it adds 0.35 for the IP mismatch, so it would not. The stub needs updating to reflect the new question set.
- Against live Jev, the exact probability varies; the test asserts only the band.

## Related tests to add

- B-FR-02: unclear band (0.3 to 0.7) → external risk check called; pass → step 3.
- B-FR-03: high band (≥ 0.7): resale cart that passes every rule → declined, no charge.
- B-FR-04: Jev times out → rules verdict used (review → external check), order not broken.
