# Article notes: the Version B fraud decision (step 2)

*Working notes, now merged into the [Part 2 article](part2-substack.md) and kept for the record (formerly `article/fraud-decision.md`). They cover the first AI decision in Version B: the fraud check in step 2. Source material: [design/FRAUD_DECISION_DRAFT.md](../design/FRAUD_DECISION_DRAFT.md) and test [B-FR-01](../design/tests/FRAUD_AI_APPROVE.md). Numbers are from one live run on 2026-12-04.*

Suggested section title: **Adding AI to a checkout fraud check without letting it run the checkout**

## Where we start

Version A is a legacy checkout with no AI. Step 2 runs a few fraud rules and adds up a score:

| Rule | Points |
|---|---|
| IP country differs from billing country | +40 |
| 3 or more checkout attempts in the last hour | +40 |
| Account under 7 days old and order over $500 | +30 |
| Agent order with no human present | +10 |

Under 40 is approved. 40 to 69 is unclear and goes to a paid external risk service. 70 or more is declined.

Rules like these are cheap, fast and easy to audit. They're also blunt. A loyal customer ordering a T-shirt from a hotel in Paris scores 40 and pays for an external check. A fraudster on a day-old account, using a US IP and one checkout attempt, ships four laptops to a freight forwarder: only the new-account rule fires, the score is 30, and the order sails through.

Version B asks whether an AI judgment in step 2 can do better, while keeping one rule from the architecture: **AI never decides what runs next.** It answers typed questions inside a step, the code decides, and every answer has a rules fallback.

The model is Jev from TypeSafe, a "System One" model. It doesn't generate text. It returns typed answers: a probability for a yes/no question (a *Noul*), a pick from a list (a *Choice*), or a position on a scale (a *Score*).

## Three mistakes in the first draft

The first wiring of step 2 worked, but reviewing it against the architecture turned up three problems.

**1. The AI saw only what the rules saw.** Its input was the same eight numbers the rules use. A model given a rule's inputs can at best copy the rule. The reason to use AI is that it can read things an `if` statement can't: whether a name, username and email look like one real person, whether a cart looks like a resale haul, whether a shipping address looks like a freight forwarder.

**2. The AI chose the action.** A Choice question asked Jev to pick *approve*, *review* or *decline*. That breaks the "AI never decides what runs next" rule, and it hides the thresholds inside the model, where you can't tune them or explain them to an auditor.

**3. "Unsure" was treated as "failed".** The step fell back to the rules whenever an answer's confidence was low. For fraud, the uncertain middle is a real answer: it means "run the external check".

## The redesign

**Give the model more than the rules see.** The input is now a JSON object: the buyer (name, username, email, account age, order count), billing and shipping address, the cart lines, the risk signals and the channel. (This meant adding `name` and `username` to the customer model.)

**Ask narrow yes/no questions, not "what should we do?"** Five Nouls go in one request. Jev evaluates them in parallel, so the extra questions add almost no time.

| Question | True means |
|---|---|
| `fraudulent` | Stolen card or taken-over account, overall |
| `identity_mismatch` | Name, username, email and addresses don't look like one real person |
| `resale_cart` | High-value, easy-to-resell items, or multiples of one |
| `address_risk` | Suspicious shipping destination, such as a freight forwarder |
| `agent_off_intent` | For agent orders: the cart doesn't fit the mandate's purpose |

**Let the code turn probabilities into a verdict**, with the same three bands the rules use:

| Probability | Verdict |
|---|---|
| < 0.3 | approve |
| 0.3 to 0.7 | external risk check |
| ≥ 0.7 | decline |

If Jev times out or errors, the step uses the rules verdict, exactly as in Version A. The client makes no retries: on the critical path, a late AI answer is worth less than an immediate rules answer.

## What the first live run showed

Two orders, each sent twice to `jev-1.14.0`:

- **The traveler:** a 400-day-old account, one $25 T-shirt shipped home, IP country France. The rules say 40, external check.
- **Clear fraud:** a one-day-old account with a random username and a throwaway email, four laptops shipped to a freight-forwarder address.

| Order | `fraudulent` | `identity_mismatch` | `resale_cart` | `address_risk` |
|---|---|---|---|---|
| Traveler | 0.51 to 0.52 | 0.09 | 0.04 to 0.05 | 0.03 |
| Clear fraud | 0.71 to 0.75 | 0.85 | 0.73 to 0.74 | 0.88 |

Each call took about 80 to 90 ms after the first (190 ms cold) and used about 900 input tokens. Output tokens aren't billed. Repeat runs moved by 0.04 at most.

**The surprise: the broad question was the weak one.** The three specific questions separated the orders cleanly, under 0.1 against over 0.7. The overall `fraudulent` question put the honest traveler at 0.52: unsure, so off to the external check, the very result we were trying to avoid. A vague question like "is this fraud?" lets one odd signal, here the foreign IP, pull the answer toward the middle. A narrow question like "do these identity details fit one person?" has a clear answer.

## The decision: any one fails

The verdict now comes from the specific questions, with an "any one fails" gate:

- **Any** gate question ≥ 0.7 → decline
- otherwise, **any** gate question from 0.3 to 0.7 → external check
- **all** below 0.3 → approve

The gate questions are `identity_mismatch`, `resale_cart` and `address_risk`, plus `agent_off_intent` for agent orders only. `fraudulent` is still asked and logged, but it doesn't gate.

On the live run, the traveler's highest gate answer is 0.09, so approve: no paid check, no friction. The fraud order's is 0.88, so decline.

We chose an OR gate over a weighted average on purpose. Each question names a distinct fraud pattern, and one clear pattern is enough to act on; averaging would let a clean identity dilute an obvious resale cart.

## What's still open

- **A handful of orders prove nothing.** The labeled eval set is being built a few cases a day rather than generated in one go: good cases, especially the ones the rules get wrong, take thought, and a big generated set mostly repeats easy ones. It will compare AI and rules on fraud caught, real shoppers declined, how many orders go to the paid external check, latency, and tokens.
- **The OR gate's weak spot, first evidence.** A real shopper buying two laptops as gifts might score high on `resale_cart` alone. In a later live run, two laptops on an older account scored 0.40: sent to the external check, not declined. That's the behavior we wanted, on one order.

## Decided since

- **The AI decides the verdict on its own.** The rules verdict is still computed and logged, but used only if Jev fails. Two gentler options stay on file in case the eval shows a need: let the AI move the rules verdict by at most one band, or let it only ever add risk. Capping the AI by the rules now would blur what the eval measures, and the external check already backs up the uncertain middle.
- **The middle band works as designed.** A 20-day-old account shipping a laptop to another state scored `address_risk` 0.61, so it went to the external check. The rules had scored it 0 and would have approved it without a look: here the AI is more careful than the rules, not less.
- **Privacy is deferred.** Buyer details go to the model as-is. With synthetic data that's fine; masking or a data processing agreement is a production task.
- **A side catch: tax rounding.** Writing the expected totals for that test exposed that the Python and Java versions rounded an exact half cent differently ($83.625 became $83.62 in one, $83.63 in the other). Both now round down, using whole-number math. Writing precise expected values in design-level tests finds bugs before any test code exists.

## Takeaways

1. **Give the AI something the rules can't use**, or it can only copy them.
2. **Ask the model for judgments and keep decisions in code.** Thresholds you can see are thresholds you can tune and explain.
3. **Narrow questions beat broad ones.** "Do these details fit one person?" was decisive; "is this fraud?" wasn't.
4. **Treat "unsure" as an answer.** In fraud, the middle band has its own action.
5. **Measure early.** One cheap live run reversed a design choice before any code depended on it.
