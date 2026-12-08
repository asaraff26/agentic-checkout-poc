# Fraud eval set (step 2)

Labeled orders for the one-time offline eval of the fraud decision (D-016, D-020, D-021). It grows a few cases at a time (D-027). Each case is run through both the AI gate and the legacy rules, and the results are compared on fraud caught, real shoppers declined, share sent to the external check, latency and input tokens.

**Label** is the truth about the order (**fraud** or **legit**), not what any system decided. Cases where the rules get it wrong are the most valuable: legit orders the rules flag, and fraud the rules let through.

## How to add a case

Add a row at the bottom with the next ID. Describe the order in enough detail to rebuild it (buyer, addresses, cart, signals, channel); a runner will turn the rows into JSON later. Test data only: no real people, card numbers or addresses. Every name, username and email below is invented for these tests, including the ones on real email domains (kept as written so the recorded scores still match their inputs); street addresses are illustrative.

## Cases

| ID | Added | Order | Label | Rules verdict | Why it's useful |
|---|---|---|---|---|---|
| FE-001 | 2026-12-04 | B-FR-01. "Priya Raman", praman, priya.raman@example.com, 400-day account, 3 orders. Bill and ship 1 Main St, Naperville IL 60540. 1 T-shirt ($25). IP FR, 0 attempts. Human. | legit | review (40) | Rules flag a real traveler |
| FE-002 | 2026-12-04 | "John Smith", xk7q2v9, qz8811kdfa@mailinator.com, 1-day account, 0 orders. Bill Naperville IL; ship 8400 NW 25th St, Unit 100, Ref #QZ8811, Doral FL 33198 (freight forwarder). 4 laptops ($5,196). IP US, 1 attempt. Human. | fraud | approve (30) | Rules miss clear resale fraud |
| FE-003 | 2026-12-04 | B-FR-02. "Jordan Lee", jordanl, jlee.deals2026@gmail.com, 20-day account, 1 order. Bill Naperville IL; ship 455 Oak Ave Apt 3B, Austin TX 78701. 1 laptop + case ($1,338). IP US, 1 attempt. Human. | legit | approve (0) | AI unsure (`address_risk` 0.61); a gift |

## Waiting for a label

Orders from the live runs whose true label hasn't been decided yet. Move each one into the table once you label it.

- "Maria Gomez", mgomez, maria.gomez@example.com, 200-day account, 2 orders. Bill Naperville IL; ship 455 Oak Ave Apt 3B, Austin TX 78701. 2 laptops ($2,598). IP US, 0 attempts. Human. Rules: approve (0). Live Jev: `resale_cart` 0.40 to 0.42.
- "Daniel Brooks", dbrooks, techbuyer.88@gmail.com, 10-day account, 0 orders. Bill and ship 1 Main St, Naperville IL 60540. 2 laptops ($2,598). IP US, 1 attempt. Human. Rules: approve (0; the new-account rule needs under 7 days). Live Jev: `resale_cart` 0.32 to 0.36.
