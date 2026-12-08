# AI Has to Earn Its Place

*Agents in the Wild, Part 2: I tried to make a legacy checkout AI-native. Most of it didn't need AI.*

> LinkedIn edition, copied from the working doc on 2026-12-07. A shorter version of the [Substack edition](part2-substack.md), with no tables, since LinkedIn articles don't render them.

In [Part 1](https://www.linkedin.com/pulse/agents-eating-software-yet-aravind-saraff-b9umc/), I went looking for AI agents running inside core business transactions and found very few. The ones with real numbers sat in back-office work, not in the flow a customer actually touches. So in Part 2, I built one.

The question behind it: from 2026 on, should "could this be agentic?" be a standard question in every software design? I think it should be a question, not an assumption. My answer so far: sometimes, and in narrower cases than you'd expect.

## The setup

Picture a monolithic commerce engine whose vendor is going out of business, and six months to replace it. I chose to build rather than buy, partly so we decide where AI goes and see what it costs. Checkout comes first: eight steps, from turning the cart into an order, through fraud, tax, payment and shipping, to recommending related items.

## Version A: design the legacy checkout first

Before adding any AI, I designed today's checkout as it is: all eight steps as fixed rules. It sounds like a detour. It turned out to be the most useful thing I did, because every legacy rule plays three roles once AI arrives:

- **The baseline.** AI has to beat the rule on numbers, not on impressions.
- **The fallback.** When the AI is slow, unsure or down, the rule decides, so the checkout never gets worse than it is today.
- **The test harness.** The legacy tests must still pass with AI switched on.

## Version B: every step faces the same scorecard

One rule held throughout: **AI never decides what runs next.** It only answers questions inside a step; code makes the decision, and if the AI fails, the old rule decides.

Every candidate step was scored on accuracy against the old rule, cost per task, total cost, latency, the smallest model that does the job, and what happens when it fails. Each ends with a verdict: adopt, hybrid or reject. Reject is a valid result.

## Where AI won: the fraud check

The legacy fraud check adds up points: a foreign IP, repeated attempts, a new account with a big order. Rules like these are cheap and easy to audit, but blunt. A loyal customer buying a T-shirt from a hotel in Paris gets flagged and pays for an external risk check. A fraudster on a day-old account, shipping four laptops to a freight forwarder, scores low and sails through.

I used Jev, a model that returns typed answers instead of text ([introduced earlier in this series](https://www.linkedin.com/pulse/ai-doesnt-chat-quick-introduction-jev-aravind-saraff-dwejc/)). My first draft made three mistakes: the AI saw only what the rules saw, it chose the action itself, and "unsure" was treated as a failure.

The redesign gives the model what rules can't use, such as names, emails, addresses and cart lines, and asks it narrow yes/no questions. Do these details look like one real person? Does the cart look like a resale haul? Is the address a freight forwarder? Code turns the answers into a verdict: any answer at 0.7 or more declines, any between 0.3 and 0.7 goes to the external check, and all under 0.3 approve.

The surprise from the first live run: the broad question, "is this fraudulent?", was the weak one. It put the honest traveler at 0.52, right in the uncertain middle. The narrow questions separated the honest order from the fraud cleanly: under 0.1 against over 0.7.

It's also cheap: about 900 input tokens and 80 to 90 ms per call, roughly $38 per million orders. The bigger saving may be the paid external checks it no longer needs.

## Where AI lost: the address check

The first plan let a model judge the rare unclear address. It didn't survive review. An address lookup API answers that question deterministically: it finds the address or it doesn't. A model would add cost, delay and uncertainty for a judgment we don't need. The cheapest AI is the one you don't call.

## Recommendations: machine learning was already there

The checkout already has a recommender that suggests things like "people who bought X also bought Y". The plan keeps it picking about five candidates, lets AI rank them, and keeps the business rules in code. Where could AI beat it? With new shoppers and new products, which have no purchase history to learn from. The likely verdict is hybrid, still to be confirmed by an offline test.

## Version B's verdict

AI earned a place in only a few cases, always as a hybrid with the rules as the fallback: the fraud check, and likely recommendations for new shoppers and products. Everything else is better served by rules and plain code, which are cheaper, faster and easier to audit.

One caution on cost: tokens are often only a fraction of what AI really costs to run. Hosting the model, keeping a log of every AI decision, re-testing when the model changes, safety checks and monitoring all cost money too. Treat every figure here as a lower bound.

## What's next

Version C turns the question around. Instead of adding AI one step at a time, an agent runs all eight steps, with the existing code wrapped around it as its harness: the agent proposes each move, and the harness checks it, carries it out, and falls back to the rules when needed. Can that match Version B on the same scorecard? After that comes the front door for AI shopping agents.

**Takeaways so far**

1. Design the legacy version first. Its rules become the baseline, the fallback and the test harness.
2. Ask the model for judgments and keep decisions in code.
3. Narrow questions beat broad ones.
4. Sometimes the answer is no AI.
5. Token cost is a lower bound.

The full version, with the scorecard, the live numbers and the fraud decision diagram, is on Substack: [link to the Substack article].
