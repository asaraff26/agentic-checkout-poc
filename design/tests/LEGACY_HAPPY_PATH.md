# Test LEG-HP-01: legacy checkout happy path

Design-level test case for the legacy setup (Version A) in [LEGACY_ARCHITECTURE.md](../LEGACY_ARCHITECTURE.md). It states what a correct implementation must do; code-level tests are generated from it later.

**Scope:** one returning shopper buying through the online web portal, low-risk order, everything in stock, every step succeeds. No AI is involved anywhere.

## Scenario

```gherkin
Feature: Legacy human checkout (Version A)

  Scenario: LEG-HP-01 online shopper buys a T-shirt and a monthly plan on the web portal
    Given the checkout runs as Version A (rules only, no decision layer)
    And a returning online shopper "cus_1", signed in to the web portal, with 3 earlier orders and an account 400 days old
    And their billing and shipping address is "1 Main St, Naperville, IL 60540, US"
    And a tokenized card "tok_test_1"
    And the request comes from IP country "US" with 0 checkout attempts in the last hour
    And the cart holds:
      | sku      | name               | unit price | qty | tags         |
      | SKU-TEE  | T-shirt            | $25.00     | 1   |              |
      | SKU-PLAN | Pro plan (monthly) | $19.99     | 1   | subscription |
    And all items are in stock
    When the shopper clicks Buy on the web portal's checkout page
    Then the web portal sends the order to the checkout endpoint (POST /checkout)
    And the order status is "confirmed"
    And the card is charged exactly once for $47.80
    And the Pro plan entitlement is granted
    And a shipment is booked with a carrier and an expected delivery date
    And one confirmation email is sent, showing the expected delivery date
    And the web portal's confirmation page shows the expected delivery date and 4 recommendations
```

## Expected result at each step

| Step | Expected result | Why |
|---|---|---|
| 1 Checkout | Order draft created; subtotal **$44.99** | 2500 + 1999 cents; cart valid; channel is human (web portal) |
| 2 Eligibility + fraud | Eligible; risk score **0**, verdict **approve** | Token present; $44.99 under the order limit; IP country = billing country, 0 recent attempts, account is not new |
| 3 Tax + address | Tax **$2.81**; total **$47.80**; address **match** | IL rate 6.25% of $44.99 = $2.811875, rounded down to $2.81 (D-025); billing and shipping postal codes are equal |
| 4 Charge | One charge of **$47.80**; a charge ID is returned | Exactly once, keyed on the order |
| 5 Entitlements | Entitlement granted for **SKU-PLAN** only | Only the subscription item creates an entitlement |
| 6 Routing, inventory + shipment | Routing **standard**, warehouse **WH-CENTRAL**; stock reduced by 1 for each item; shipment booked with a carrier and an expected delivery date | No fragile or hazmat items; all in stock |
| Order | Status **confirmed** | Steps 1-6 all succeeded |
| 7 Confirmation email | One email to the shopper, **standard** template, includes the expected delivery date from step 6 | Legacy always uses the standard template |
| 8 Recommendations | **SKU-MUG, SKU-LAPTOP, SKU-CASE, SKU-CLEAN**, in that order | The recommender's own order, minus items just bought, top 4 |

## Must also be true

- **No compensation ran:** nothing refunded, no entitlement revoked.
- **No AI was used:** no decision calls, 0 tokens in and out.
- **Audit trail:** one record per step, eight in total, each with outcome "ok", in step order 1 to 8.
- **What the shopper sees:** the web portal's confirmation page, with the order ID, total $47.80, the expected delivery date and the 4 recommendations.

## Test data notes

- Prices, tax rate, warehouse name and recommender order come from the POC's synthetic catalog and stand-in services. They are test data, not real business rules.
- The design doesn't yet say how the shipping service picks the carrier or calculates the date. Until it does, this test only checks that both exist and that the date is after the order date.

## Related tests to add

- LEG-HP-02: same order replayed with the same idempotency key → same order, still one charge.
- LEG-ERR-*: one test per failure path in the flow (declined by score, declined by the external risk check, failed with no money moved, refunded after step 5 or step 6).
