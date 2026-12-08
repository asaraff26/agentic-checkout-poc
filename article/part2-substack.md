# Does Every Software Design Need an Agent Now?

*Agents in the Wild, Part 2: turning a legacy checkout into an AI-native one, and what it costs.*

> Substack edition, copied from the working doc on 2026-12-07. The working doc is where edits happen; this file is the repo copy. The fraud-gate picture in the working doc is reproduced here as a Mermaid diagram. Shorter editions: [LinkedIn article](part2-linkedin-article.md), [LinkedIn post](part2-linkedin-post.md).

## Where Part 1 left off

In [Part 1](https://trymakesense.substack.com/p/agents-in-the-wild-whats-really-running), I went looking for AI agents running inside core business transactions and found very few. The ones with real numbers behind them sat in back-office work, such as claims and customer support, not in the flow a customer actually touches.

So in Part 2, I build one. I take a legacy e-commerce checkout, the kind a software architect owns, and try to make it AI-native one step at a time, keeping score as I go.

The question behind it: from 2026 on, should "could this be agentic?" be a standard question in every software design? It should be a question, not an assumption: many steps are better served by deterministic rules, which are cheaper, faster and easier to audit. The [AWS Well-Architected Responsible AI Lens](https://docs.aws.amazon.com/wellarchitected/latest/responsible-ai-lens/responsible-ai-lens.html) makes the same point: one of its focus areas asks teams to validate the need for AI before building. And when the answer is yes, what does it really cost? My answer is "sometimes, and in narrower use-cases than you'd expect". I show one of each: step 2, the fraud check, where AI earns its place, and step 3, the address check, where it doesn't; the architecture in the prototype's README shows where they sit in the eight-step flow.

## The problem and the plan

**The problem.** My organization runs on a monolithic commerce engine whose vendor is going out of business. We have six months to replace it.

**The approach.** As the engineering leader, I would start the way any replatforming starts: document the current business use cases and the technical must-haves. Then I would run two tracks in parallel: a request for proposals to commerce platform vendors (Shopify Plus, commercetools, Salesforce Commerce Cloud, SAP Commerce Cloud, Adobe Commerce, BigCommerce), and a custom solution architecture from our own architects.

I choose the homegrown solution, for three reasons: third-party licensing and usage costs; vendor lock-in, since we are replacing one platform precisely because we depended on its vendor; and how little, or how rigidly, the vendor platforms let us use AI in the flow. Building it ourselves means we decide where AI goes, and we see what it costs. Six months is tight, so we start with the riskiest, highest-value flow, checkout, and replace the rest piece by piece.

**The twist.** I try to make the new checkout as agentic as it sensibly can be, and I keep score: for each step, does AI earn its place, and what does it cost?

Now imagine a migration assistant (the big cloud vendors already offer tools like this for cloud migration, if not yet for AI) that crawls the monolith's code and architecture and comes back with a plan for checkout: eight steps, each with a first verdict on whether AI belongs there.

| # | Step | What it does | First verdict |
|---|---|---|---|
| 1 | Checkout | Turns the cart into an order | Code. The front door is decided by channel, not guessed |
| 2 | Eligibility and fraud | Checks the payment can be used and scores fraud risk | Hybrid. Hard checks stay code; fraud risk is a judgment |
| 3 | Tax and address | Calculates tax, checks the address | Code, with AI for the rare unclear address |
| 4 | Charge | Takes the payment | Code. Money moves exactly once |
| 5 | Entitlements | Turns on what was bought, starts any subscription | Code. Exact and reversible |
| 6 | Routing, inventory and shipment | Picks the warehouse, books the carrier, updates stock | Hybrid. AI for routing exceptions only |
| 7 | Confirmation email | Tells the customer, with the expected delivery date | Code. AI may pick the template |
| 8 | Recommendations | Suggests related items | AI. The strongest candidate |

The AI-assistant also flags that the new checkout needs two front doors: one for people, and one for AI shopping agents that speak the new agent-commerce protocols (ACP for the checkout itself, AP2 for proof that a human approved the purchase). Both doors lead into the same deterministic core.

Those are first verdicts. The rest of this article is about testing them.

## Version A: design the legacy checkout first

Before adding any AI, I designed today's checkout as it is: a shopper on the web portal, all eight steps as fixed rules, no AI and no agent front door. I call it Version A.

It sounds like a detour. It turned out to be the most useful thing I did, because every legacy rule plays three roles once AI arrives:

- **The baseline.** AI has to beat the rule on numbers, not on impressions.
- **The fallback.** When the AI is slow, unsure or down, the rule decides, so the checkout never gets worse than it is today.
- **The test harness.** The legacy tests must still pass with AI switched on.

Designing the boring version also forced the hard questions that have nothing to do with AI:

- **What happens after money moves?** An order is saved as *Charged* the moment the card is charged. Any error after that, including a crash, ends in a full refund and an "order cancelled" email that serves as the shopper's proof. A recovery job sweeps up stuck orders every five minutes.
- **Who looks at a borderline order?** Nobody. There is no human in the loop. An unclear fraud score goes to an external risk service, such as LexisNexis ThreatMetrix, and if that service is down, the order is declined, since no money has moved yet.
- **Where does the delivery date in the email come from?** A shipping service in step 6. The first diagram simply didn't have one.

The design is written as diagrams in the repo, with a design-level test for each path. The first, LEG-HP-01, is a returning shopper buying a T-shirt and a monthly plan, with the expected result spelled out at every step: subtotal $44.99, tax $2.81 (tax rate is not important), one charge of $47.80, four recommendations in a fixed order. Code is generated from the design, not the other way round.

## The scorecard: AI has to earn its place

Version B adds AI to the same checkout, but only where it beats the legacy rule. One rule from the architecture holds throughout: **AI never decides what runs next.** It only answers questions inside a step; code makes the decision, and if the AI fails, the old rule decides.

Every candidate step goes through the same scorecard:

| Criterion | Passes when |
|---|---|
| Accuracy | On test orders where the right answer is known, the AI beats the old rule by a clear margin |
| Cost per task | The AI cost per order, times the expected number of orders, stays below what the step is worth |
| Total cost | Tokens plus everything around them (extra services, guardrails, monitoring) still stays below that value |
| Latency | The time AI adds fits the step's budget: tight while the shopper is waiting (steps 2 and 6), looser after the order is confirmed (steps 7 and 8) |
| Model choice | The smallest, cheapest model (fixed for now; a model router such as OpenRouter could choose it later) that passes the accuracy bar is used |
| Failure behavior | A timeout, error or low confidence falls back to the legacy rule, with no new error paths for the shopper |

Each candidate ends with a written verdict: **adopt**, **hybrid** or **reject**. Reject is a valid result. The "total cost" row came from an interview with LSEG's CTO, where tokens were described as often only about a quarter of total AI spend.

The list of candidates also grew. Steps 4 and 5 stay exact code: money and access can't be approximate. But AI can decide *what* goes into them beforehand. An optional "find savings" step could look up manufacturer coupons for items in the cart, or suggest using loyalty points that are about to expire, with code checking each offer before applying it. The legacy flow only applies the codes a shopper types in.

## Version B, step 2: adding AI to the fraud check without letting it run the checkout

The fraud check is where AI is most likely to earn its place, so it went first.

### Where the rules start

Version A's step 2 adds up a score from a few rules:

| Rule | Points |
|---|---|
| IP country differs from billing country | +40 |
| 3 or more checkout attempts in the last hour | +40 |
| Account under 7 days old and order over $500 | +30 |
| Agent order with no human present | +10 |

Under 40 is approved, 40 to 69 goes to the paid external risk check, and 70 or more is declined.

Rules like these are cheap, fast and easy to audit. They're also blunt. A loyal customer ordering a T-shirt from a hotel in Paris scores 40 and pays for an external check. A fraudster on a day-old account, with a US IP and one checkout attempt, ships four laptops to a freight forwarder: only the new-account rule fires, the score is 30, and the order sails through.

The model is Jev from TypeSafe, a "System One" model (introduced in [an earlier article in this series](https://substack.com/home/post/p-219376175)). It doesn't generate text. It returns typed answers: a probability for a yes/no question, a pick from a list, or a position on a scale.

### Three mistakes in the first draft

1. **The AI saw only what the rules saw.** Its input was the rules' eight numbers, so at best it could copy them. The point of AI is to read what a fixed rule can't: whether a name, username and email look like one real person, whether a cart looks like a resale haul, whether an address looks like a freight forwarder.
2. **The AI chose the action.** A question asked Jev to pick approve, review or decline. That breaks "AI never decides what runs next", and it hides the thresholds inside the model, where nobody can tune them or explain them to an auditor.
3. **"Unsure" was treated as "failed".** The step fell back to the rules whenever confidence was low. In fraud, the uncertain middle is a real answer: it means "run the external check".

### The redesign

The model now gets more than the rules see: the buyer's name, username, email, account age and order history, both addresses, the cart lines, the risk signals and the channel. It answers narrow yes/no questions in one request, evaluated in parallel:

| Question | True means |
|---|---|
| `identity_mismatch` | Name, username, email and addresses don't look like one real person |
| `resale_cart` | High-value, easy-to-resell items, or multiples of one |
| `address_risk` | Suspicious shipping destination, such as a freight forwarder |
| `agent_off_intent` | For agent orders: the cart doesn't fit the purpose the human approved |
| `fraudulent` | Stolen card or taken-over account, overall |

Code turns the probabilities into a verdict, using the same three bands as the rules: under 0.3 approve, 0.3 to 0.7 external check, 0.7 or more decline. If Jev times out or errors, the rules decide. There are no retries: while the shopper waits, a late AI answer is worth less than an instant answer from the rules.

### What the first live run showed

Two orders, each sent twice to Jev (`jev-1.14.0`): an honest traveler (a 400-day-old account, one $25 T-shirt shipped home, IP in France) and clear fraud (a one-day-old account with a random username and a throwaway email, four laptops to a freight forwarder).

| Order | `fraudulent` | `identity_mismatch` | `resale_cart` | `address_risk` |
|---|---|---|---|---|
| Traveler | 0.51 to 0.52 | 0.09 | 0.04 to 0.05 | 0.03 |
| Clear fraud | 0.71 to 0.75 | 0.85 | 0.73 to 0.74 | 0.88 |

**The surprise: the broad question was the weak one.** The three specific questions separated the orders cleanly, under 0.1 against over 0.7. The overall `fraudulent` question put the honest traveler at 0.52, which would have sent him to the paid external check, the very result we were trying to avoid. A vague question lets one odd signal, here the foreign IP, pull the answer toward the middle. A narrow question has a clear answer.

### The decision: any one fails

The verdict now comes from the specific questions (the higher the number, the riskier the transaction):

- **any** of them at 0.7 or more → decline;
- otherwise **any** from 0.3 to 0.7 → external check;
- **all** under 0.3 → approve.

```mermaid
flowchart LR
    order["Order details<br/>buyer, cart, addresses"] --> jev["Jev<br/>4 yes/no questions"]
    jev --> gate{"Highest<br/>answer?"}
    gate -- "every answer under 0.3" --> approve["Approve"]
    gate -- "any answer 0.3 to 0.7" --> ext["External risk check"]
    gate -- "any answer 0.7 or more" --> decline["Decline"]
    jev -. "timeout or error" .-> rules["Legacy rules decide"]
```

Jev answers the questions; code reads the highest answer and picks one of three outcomes. If Jev is slow or down, the legacy rules decide.

`fraudulent` is still asked and logged, but it doesn't decide. Acting on any single red flag works better here than averaging the answers: each question looks for a different kind of fraud, and one clear sign is enough to act on. An average would let a clean identity hide an obvious resale cart.

On the live run, the traveler's highest answer is 0.09, so he's approved with no paid check. The fraud order's is 0.88, so it's declined. And in a later run, a 20-day-old account shipping a laptop to another state scored 0.61 on `address_risk` and went to the external check, where the rules had scored it 0 and would have waved it through. Here the AI is more careful than the rules, not less.

The AI decides the verdict on its own; the rules verdict is computed and logged, but only used if Jev fails. Letting the rules overrule the AI would make it hard to tell how good the AI really is, and the external check already backs up the uncertain middle.

### Still open

A handful of orders proves nothing. The labeled evaluation set grows a few cases a day, written by hand, because good cases, especially the ones the rules get wrong, take thought. The gate's known weak spot is a real shopper buying two laptops as gifts: one run scored that 0.40 on `resale_cart`, which sends it to the external check rather than declining it. That's the behavior we want, but it's one order.

## Where AI lost: the address check

The AI-assistant's first verdict for step 3 was code with a little AI: let a model judge the rare unclear address, where billing and shipping don't match neatly.

It didn't survive review. An address lookup API answers that question deterministically: it either finds the address or it doesn't. A model would add cost, latency and uncertainty to the critical path in exchange for a judgment we don't need. So step 3 is no AI at all, and its candidate is marked "leaning reject".

It's the least exciting result in this article and maybe the most useful. The cheapest AI is the one you don't call, and sometimes the right answer to "could this be agentic?" is "a normal API already does this".

## Step 8: recommendations, where the legacy already uses machine learning

Recommendations were "AI" long before large language models. Today's checkout already has a custom recommender. It looks at what the shopper bought before, what other shoppers bought together and what's in stock, and suggests things like "people who bought X also bought Y". So for step 8 the question is narrower: can a general-purpose AI model pick better suggestions than the recommender already does?

The plan keeps the same split as the fraud check: AI judges, code decides.

- **The recommender picks the candidates.** It proposes about five products that could go with this order.
- **The AI ranks them.** For each candidate it answers one question, "how well does this product fit this order?", on a scale. The best four are shown on the confirmation page.
- **Code keeps the business rules.** Only items in stock, nothing the shopper just bought, no restricted pairings, and any promotion or margin rules.

*Where could AI actually beat the recommender*? With shoppers and products that have no history. The recommender learns from past purchases, so a first-time shopper or a brand-new product gets generic suggestions. An AI model can reason from what the items are, for example that a laptop goes with a case and a mouse, without any purchase history. So the likely verdict is hybrid: the recommender for known shoppers and products, AI for new ones.

Proving it is harder than for fraud. Whether shoppers click and buy can only be measured with real shoppers, which a prototype doesn't have. So the test is offline: made-up orders where we know what the shopper bought next, checking how often that item lands in the top four, the AI's ranking against the recommender's own. The first signal is mixed: in one test run, the AI wasn't confident enough to use in 10 of 29 calls, so the recommender's order was kept.

Cost works differently too. Step 8 runs after the order is confirmed, so speed barely matters. But it runs on every order, and the AI answers one question per candidate, so more candidates means more tokens. Keeping the shortlist to about five keeps that cost down.

## What it costs

The fraud check is cheap to run. Measured on the live runs, each Jev call used about 900 input tokens and took 80 to 90 ms once warm (190 ms on the first, cold call). Output tokens aren't billed. At the $0.042 per million input tokens used in the Jev article, that's about $0.00004 per order, or roughly $38 per million orders.

The bigger saving may be the calls it avoids. Every borderline order the rules send to the paid external risk service costs money and adds a delay; the traveler in the test is one the AI approves outright.

**A note on what these numbers leave out.** This prototype uses a one-time offline evaluation against the legacy rules. Continuous evaluation after launch, production safety checks and monitoring are deliberately out of scope, and so is the cost of the external risk service. Tokens are often only a fraction of what AI really costs to run (the rest goes to hosting the model, keeping a log of every AI decision, re-testing whenever the model or prompt changes, safety checks and monitoring), so treat every figure here as a lower bound.

## How it was built

The prototype is one repository with three parts: the design, a Java implementation and a Python implementation. The design is the source of truth. Diagrams are written as text (Mermaid) so every change shows up line by line, like a code change, and every change goes through a pull request that I review before it lands.

I worked with two AI assistants at once: one in a chat window for design and reasoning, and a coding agent inside my editor for implementation and live tests. Neither can see the other's conversation, so the repository became their shared memory. A decision log in the repo records every decision, why it was made, what else was considered, and which session made it. It holds 29 entries so far, and most of the reasoning in this article comes straight from it.

One simple strategy paid off more than I expected:

- **Measure early.** One cheap live run reversed a design choice, gating on the broad fraud question, before any code depended on it.

## Takeaways so far

1. **Design the legacy version first.** Its rules become the baseline, the fallback and the test harness for everything AI does.
2. **Give the AI something the rules can't use**, or it can only copy them.
3. **Ask the model for judgments and keep decisions in code.** Thresholds you can see are thresholds you can tune and explain.
4. **Narrow questions beat broad ones.** "Do these details fit one person?" was decisive; "Is this fraud?" wasn't.
5. **Treat "unsure" as an answer.** In fraud, the middle band has its own action.
6. **Sometimes the answer is no AI.** An address lookup API beat a model for step 3.
7. **Token cost is a lower bound.** Evals, guardrails, monitoring and the services around the model cost real money too.

## Version B's verdict, and what's next

That is where Version B ends. After each step went through the same scorecard, AI earned a place in only a few cases, and always as a hybrid with the rules as the fallback. The fraud check (step 2) is one. Recommendations (step 8) are likely another, but only for new shoppers and new products, where the existing recommender has no history to learn from; the offline test still has to confirm it. Everything else is better served by rules and plain code, which are cheaper, faster and easier to audit. The address check, for example, uses a lookup API.

Version C turns the question around. Instead of adding AI one step at a time, an agent runs all eight steps, with the existing code wrapped around it as its harness: the agent proposes each move, and the harness checks it, carries it out, and falls back to the rules when needed. The test is whether that can match Version B on the same scorecard. After that comes the agent front door, where AI shopping agents check out through ACP and AP2, and the evaluation (or evals) keeps growing until the numbers mean something.
