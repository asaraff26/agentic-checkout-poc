# Decision log

Every decision about the design, with the reasoning behind it. This is the shared memory between the work sessions (claude.ai chat and Claude Code in VS Code) and the source for the article's "how we decided" story.

## Format

```
### D-xxx: short title
- **Date:** YYYY-MM-DD · **Where:** chat | vscode · **Status:** Accepted | Superseded by D-yyy
- **Decision:** what was decided, in one or two sentences.
- **Why:** the reasoning.
- **Alternatives considered:** what else was on the table and why it lost.
- **Affects:** files or areas it changed.
```

Newest entries go at the bottom. Entries D-001 to D-019 were written up on 2026-12-04 from earlier work; their dates are when each was decided.

---

### D-001: Replace the monolith with a homegrown build, starting with checkout
- **Date:** 2026-11-03 · **Where:** chat · **Status:** Accepted
- **Decision:** In the article's scenario, the failing commerce engine is replaced by a homegrown solution, not a vendor platform, and checkout is rebuilt first.
- **Why:** Vendor platforms bring licensing and usage costs, the same lock-in that caused the problem, and little or rigid room for AI. Building it ourselves means we decide where AI goes and see what it costs. Checkout is the riskiest, highest-value flow.
- **Alternatives considered:** Vendor RFP (Shopify Plus, commercetools, Salesforce Commerce Cloud, SAP Commerce Cloud, Adobe Commerce, BigCommerce). Run in parallel in the scenario, then rejected for the three reasons above.
- **Affects:** Article framing.

### D-002: Two front doors, one checkout core
- **Date:** 2026-11-03 · **Where:** chat · **Status:** Accepted
- **Decision:** One deterministic checkout core with two front doors: humans (web portal) and AI shopping agents (ACP for the checkout session, AP2 mandates as proof the human approved).
- **Why:** The AI-era checkout has two customer types and must serve both from the same core without trusting either blindly. Which door an order uses is decided by channel, not guessed.
- **Alternatives considered:** A separate agent checkout (duplicates pricing, tax and charge logic). Letting AI guess whether a session is automated (kept only for undeclared agents).
- **Affects:** `design/ARCHITECTURE.md`.

### D-003: One monorepo, design first
- **Date:** 2026-11-19 · **Where:** chat · **Status:** Accepted
- **Decision:** One repo with `design/`, `java/` and `python/`. The design is the source of truth; code is generated from it later.
- **Why:** The diagram matters more than the code and will change often. One copy of the design avoids two implementations drifting apart.
- **Alternatives considered:** Two separate repos with a copy of the design in each (drift); a separate design repo (more moving parts).
- **Affects:** Repo layout.

### D-004: Diagrams as Mermaid, changes by pull request
- **Date:** 2026-11-19 · **Where:** chat · **Status:** Accepted
- **Decision:** Diagrams are Mermaid text in Markdown. Every change goes through a branch and a PR that the owner reviews and merges.
- **Why:** Text diagrams show as diffs, can be edited by AI reliably, and live next to the spec and code. PRs give review and history.
- **Alternatives considered:** A drag-and-drop whiteboard (easier to edit by hand, but no diffs and separate from the repo); zip files (manual copying, no history).
- **Affects:** All of `design/`.

### D-005: Java 25
- **Date:** 2026-11-19 · **Where:** chat · **Status:** Accepted
- **Decision:** The Java project targets Java 25.
- **Why:** The owner's environment (WSL2 Ubuntu, VS Code) runs JDK 25.
- **Alternatives considered:** Java 21 (the original skeleton).
- **Affects:** `java/pom.xml`.

### D-006: Legacy baseline is Version A, human web portal, rules only
- **Date:** 2026-11-19 · **Where:** chat · **Status:** Accepted
- **Decision:** A separate legacy design describes today's checkout: a shopper on the web portal, all eight steps as fixed rules, no AI, no agent door.
- **Why:** The legacy rules are the baseline AI must beat, the fallback when AI is slow or unsure, and the test oracle. Without a clear baseline there is nothing to measure AI against.
- **Alternatives considered:** Describing only the target design.
- **Affects:** `design/LEGACY_ARCHITECTURE.md`, `design/tests/LEGACY_HAPPY_PATH.md`.

### D-007: Shipping service gives the expected delivery date
- **Date:** 2026-11-20 · **Where:** chat (PR #1 review) · **Status:** Accepted
- **Decision:** Step 6 calls a shipping service that books the carrier and returns the expected delivery date, which the confirmation email and page show. If booking fails, step 6 fails.
- **Why:** The confirmation email needs a delivery date, and only a shipping service can supply it.
- **Alternatives considered:** None; this was a gap in the first diagram.
- **Affects:** Both architecture docs.

### D-008: Happy path test written as a design-level scenario
- **Date:** 2026-11-20 · **Where:** chat · **Status:** Accepted
- **Decision:** Tests start as Given/When/Then scenarios in `design/tests/` with expected results at each step (LEG-HP-01: an online web portal shopper). They become code tests when the code is generated.
- **Why:** Design first; the scenario doubles as the acceptance test.
- **Alternatives considered:** Writing code tests first.
- **Affects:** `design/tests/`.

### D-009: Order store: in-memory cache now, persistent later
- **Date:** 2026-11-20 · **Where:** chat · **Status:** Accepted
- **Decision:** Orders are saved through one Order store interface (`save`, `get`, `find_by_idempotency_key`). An in-memory cache now; later a persistent store behind it with write-through and optimistic locking. Orders stay in the cache for 24 hours.
- **Why:** Lets the POC run without a database while keeping the swap to persistence a one-place change.
- **Alternatives considered:** Picking a database now (not needed to prove the design).
- **Affects:** `design/ORDER_MODEL.md`.

### D-010: Any error after the charge means a full refund and an "order cancelled" email
- **Date:** 2026-11-20 · **Where:** chat · **Status:** Accepted
- **Decision:** A Charged status is saved as soon as step 4 succeeds. Any error after that (step 5, step 6, or a crash) ends in a full refund and an "order cancelled" email that serves as the shopper's proof. A recovery job runs every 5 minutes and refunds orders stuck in Charged for more than 5 minutes.
- **Why:** No half-finished orders where money has moved. The email is written proof of cancellation and refund.
- **Alternatives considered:** Retrying or partially completing the order; leaving crashes undetected (the original open question).
- **Affects:** `design/ORDER_MODEL.md`, both flow diagrams.

### D-011: No human in the loop; unclear fraud scores go to an external risk check
- **Date:** 2026-11-20 · **Where:** chat · **Status:** Accepted
- **Decision:** A fraud score of 40 to 69 is settled by an external risk service (for example LexisNexis ThreatMetrix): pass continues, fail or no answer declines. The "held for review" status is removed.
- **Why:** The POC has no human reviewers. The owner has integrated LexisNexis before. Declining when the service is down is safe because no money has moved yet.
- **Alternatives considered:** Manual review queue; auto-declining everything at 40+ (turns away good customers); letting orders through when the service is down (lets fraud past during outages).
- **Affects:** Both flow diagrams, `design/ORDER_MODEL.md`.

### D-012: AI only where it earns its place, judged by a scorecard
- **Date:** 2026-11-21 · **Where:** chat · **Status:** Accepted
- **Decision:** Each AI candidate is scored against the legacy rule on accuracy, cost per task, total cost, latency, model choice and failure behavior, and gets a verdict: adopt, hybrid or reject. Reject is a valid result.
- **Why:** The point of the POC is to find out where AI is worth it, not to use it everywhere.
- **Alternatives considered:** Making the flow "as agentic as possible" (the original framing; reworded to "as agentic as makes sense").
- **Affects:** `design/ARCHITECTURE.md` (AI candidates and scorecard).

### D-013: "Find savings" is an optional candidate, not a required step
- **Date:** 2026-11-21 (made optional 2026-11-23) · **Where:** chat · **Status:** Accepted
- **Decision:** A possible AI step between steps 1 and 3 that looks up manufacturer coupons and suggests using expiring loyalty points. AI proposes; code validates and applies. Kept as an example, not a required step.
- **Why:** Shows AI adding value the legacy flow can't, without making the core flow depend on it.
- **Alternatives considered:** Making it mandatory.
- **Affects:** `design/ARCHITECTURE.md`.

### D-014: Charge and entitlements stay exact code; AI may decide what to apply beforehand
- **Date:** 2026-11-21 · **Where:** chat · **Status:** Accepted
- **Decision:** Steps 4 and 5 execute exactly and auditably in code. AI may only influence what goes into them earlier (discounts, a proactive entitlement).
- **Why:** Money movement and access must be exact. An initial "no AI here" verdict was too blunt.
- **Alternatives considered:** No AI near steps 4 and 5 at all.
- **Affects:** `design/ARCHITECTURE.md`.

### D-015: Step 3 unclear addresses use an address lookup API, not AI
- **Date:** 2026-11-23 · **Where:** chat (PR #5 review) · **Status:** Accepted
- **Decision:** Unclear addresses go to an address lookup API. Step 3 is no longer an AI step; its AI candidate is marked "leaning reject".
- **Why:** A deterministic API does the job; AI adds cost and uncertainty with no clear gain. First case where the evaluation said "a normal API is enough".
- **Alternatives considered:** AI for ambiguous addresses.
- **Affects:** `design/ARCHITECTURE.md`, `design/LEGACY_ARCHITECTURE.md`.

### D-016: One-time offline evals; continuous evals out of scope
- **Date:** 2026-11-22 · **Where:** chat · **Status:** Accepted
- **Decision:** Each AI step gets one offline eval against the legacy rule. Continuous evals, production guardrails and observability are out of scope. The POC's cost figures are therefore a lower bound, and the article says so.
- **Why:** The offline eval is what makes the adopt/reject verdict credible; continuous evals are production practice. Prompted by the LSEG CTO interview (The Stack): tokens are often only about a quarter of total AI spend.
- **Alternatives considered:** No evals at all (no way to reach a verdict); full continuous evals (beyond a prototype).
- **Affects:** `design/ARCHITECTURE.md`, the article's disclaimer.

### D-017: Local web shop to try the checkout by hand
- **Date:** 2026-12-03 · **Where:** vscode (PR #6) · **Status:** Accepted
- **Decision:** A local cart page (`web/shop.html`) served by both implementations with the same JSON API, going through the human front door into the same eight steps.
- **Why:** Makes the flow visible and lets the two implementations be compared side by side.
- **Affects:** `design/LOCAL_SHOP.md`, `web/`, both implementations.

### D-018: Carts and orders in memory or DynamoDB on the AWS Emulator, never real AWS by accident
- **Date:** 2026-12-03 · **Where:** vscode (PR #6) · **Status:** Accepted
- **Decision:** `STORE_BACKEND` picks memory or DynamoDB. DynamoDB runs on the local AWS Emulator with one table and string keys `cart#`, `order#`, `idem#`, shared by both implementations. The app refuses to start against DynamoDB unless `AWS_ENDPOINT_URL` points at the emulator or `ALLOW_REAL_AWS=1` is set on purpose.
- **Why:** A first real store behind the Order store interface (D-009), at no cost and with no risk to a real account.
- **Affects:** `design/LOCAL_SHOP.md`, `scripts/aws-emulator-env.sh`, both implementations.

### D-019: Java trusts the emulator's certificate on its own connection only
- **Date:** 2026-12-03 · **Where:** vscode (PR #6) · **Status:** Accepted
- **Decision:** The Java DynamoDB client reads `AWS_CA_BUNDLE` itself and trusts the emulator certificate only for that client.
- **Why:** The emulator guide's JVM-wide trust store setting would replace the trust store of every JVM in the shell, Maven included, breaking other HTTPS calls.
- **Alternatives considered:** `-Djavax.net.ssl.trustStore` in `JAVA_TOOL_OPTIONS` (the guide's approach).
- **Affects:** `java/` AWS store.

## Open items noticed while writing this log

- `design/LOCAL_SHOP.md` (Rules) says a non-US IP country makes the fraud check "hold or decline" the order. Since D-011 there is no hold: an unclear score goes to the external risk check. The doc (and the code it describes) should follow D-011.
