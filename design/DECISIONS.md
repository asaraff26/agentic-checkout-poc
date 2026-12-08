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

### D-020: Fraud check (step 2): AI answers narrow yes/no questions, code decides
- **Date:** 2026-12-03 · **Where:** vscode · **Status:** Accepted
- **Decision:** In version B, step 2 sends Jev a JSON object with more than the rules see (buyer name, username, email, account age, order count; billing and shipping address; cart lines; signals; channel) and asks several yes/no questions (Nouls) in one request. Code turns the probabilities into a verdict with the same three bands as the rules: under 0.3 approve, 0.3 to 0.7 external risk check (D-011), 0.7 or more decline. On timeout or error, the rules verdict is used.
- **Why:** The first draft gave Jev only the rules' eight numbers, so at best it could copy the rules; the AI's value is reading what an `if` can't (does this identity fit one person, does this cart look like resale). It also had Jev pick the action, which breaks "AI never decides what runs next" and hides the thresholds inside the model. In fraud the uncertain middle band is a real answer (go to the external check), so low confidence is not a reason to fall back to the rules.
- **Alternatives considered:** Keeping the `fraud_action` Choice (approve / review / decline), rejected for the reasons above; its "review" option also predated D-011. Falling back to the rules on any low-confidence answer.
- **Affects:** `design/FRAUD_DECISION_DRAFT.md`, `design/tests/FRAUD_AI_APPROVE.md` (B-FR-01). Step 2 code in both implementations still has the old questions.

### D-021: The fraud verdict uses an "any one fails" gate over the specific questions
- **Date:** 2026-12-04 · **Where:** vscode · **Status:** Accepted
- **Decision:** The gate questions are `identity_mismatch`, `resale_cart`, `address_risk`, plus `agent_off_intent` for agent orders only. Any of them at 0.7 or more → decline; otherwise any from 0.3 to 0.7 → external check; all under 0.3 → approve. The broad `fraudulent` question is still asked and logged, but does not gate.
- **Why:** First live run (jev-1.14.0, two orders, two runs each): the specific questions separated an honest traveler from clear fraud cleanly (at most 0.09 vs at least 0.73), while `fraudulent` put the traveler at 0.52, which would send an honest order to the paid external check. Each specific question names a distinct fraud pattern, and one clear pattern is enough to act on.
- **Alternatives considered:** Gating on `fraudulent` alone (weak separation). A weighted average of the questions (a clean identity would dilute an obvious resale cart). Still to check in the eval: one high answer alone (a real buyer of two laptops as gifts) may decline too often; if so, a single high answer goes to the external check instead.
- **Affects:** `design/FRAUD_DECISION_DRAFT.md`, `article/fraud-decision.md`.

### D-022: Customer gets name and username
- **Date:** 2026-12-04 · **Where:** vscode · **Status:** Accepted
- **Decision:** `Customer` has `name` and `username` in both implementations. In Python both default to empty, so existing JSON requests still parse.
- **Why:** The fraud question `identity_mismatch` (D-020) judges whether name, username, email and addresses fit one person; without them there is nothing to judge.
- **Alternatives considered:** None.
- **Affects:** `design/ORDER_MODEL.md`, the domain model, test data and the web shop's demo shopper in both implementations.

### D-023: Jev client is pinned, has a short timeout and no retries; tests use the stub
- **Date:** 2026-12-04 · **Where:** vscode · **Status:** Accepted
- **Decision:** The Python Jev client pins `jev-1.14.0`, sets a per-request timeout and makes no retries, and reads `TYPESAFE_API_KEY` from the gitignored `python/.env`. Automated tests keep using the offline stub; live Jev is for the eval and smoke tests. The Java Jev client is still a placeholder (it throws, so step 2 falls back to the rules).
- **Why:** Thresholds are tuned against one model version, and the `jev-latest` alias moves. Step 2 is on the critical path: a late AI answer is worth less than the rules answer now, and the SDK's default retry window is 30 seconds. The stub keeps tests free, keyless and deterministic; its numbers mean nothing for the scorecard, so the eval must use the real model. Measured: about 80 to 90 ms per call after the first, about 900 input tokens (output tokens are not billed).
- **Alternatives considered:** `jev-latest`; the SDK's default retries; running tests against live Jev (cost, a key in CI, and flaky results).
- **Affects:** `python/src/agentic_checkout/decisions/` (`jev.py`, and `base.py` / `stub.py` now accept a JSON object as state).

### D-024: Tests use a scripted stub for the external risk check
- **Date:** 2026-12-04 · **Where:** vscode · **Status:** Accepted
- **Decision:** The external risk service (D-011) gets an in-memory stub that answers `pass`, `fail` or `unavailable` as a test sets it, and records each call with the order ID and the gate question that triggered it. First used by B-FR-02 (`design/tests/FRAUD_AI_EXTERNAL_CHECK.md`), a gift shipment where `address_risk` was 0.61 to 0.62 on live Jev while the rules scored 0.
- **Why:** The middle band of the fraud decision (D-021) needs something to call, and the real service (e.g. LexisNexis ThreatMetrix) isn't available to the POC. Scripting all three answers lets each branch of D-011 be tested on its own.
- **Alternatives considered:** Keeping the orchestrator's "held for human review" path (removed by D-011). A stub that always passes (couldn't test the decline branches).
- **Affects:** `design/tests/FRAUD_AI_EXTERNAL_CHECK.md`; services and orchestrator in both implementations (not built yet).

### D-025: Tax is rounded down to the cent
- **Date:** 2026-12-04 · **Where:** vscode · **Status:** Accepted
- **Decision:** Both implementations round tax down (floor) to the cent, computing in whole numbers: rates are stored in basis points (6.25% = 625) and tax = subtotal × rate ÷ 10,000, rounded down.
- **Why:** The implementations disagreed on an exact half cent (6.25% of $1,338.00 = $83.625): Java's `Math.round` gave $83.63, Python's `round()` gave $83.62. One rule for both. Integer math because flooring a floating-point product can land one cent low (0.29 × 100 is 28.999… in floating point).
- **Alternatives considered:** Round half up (Java's old behavior); round half to even (Python's old behavior).
- **Affects:** Tax engine in both implementations, a half-cent test in both, `design/tests/` (LEG-HP-01 and B-FR-01 amounts unchanged; B-FR-02 total $1,421.62).

### D-026: AI decides the fraud verdict on its own
- **Date:** 2026-12-04 · **Where:** vscode · **Status:** Accepted
- **Decision:** In version B the fraud verdict comes from the AI gate (D-021) alone. The rules verdict is still computed and logged, and is used only when Jev times out or errors (D-020).
- **Why:** The point of the POC is to measure what the AI does; capping it by the rules would mix the two and blur the eval. The external risk check (D-011) already backs up the uncertain middle band.
- **Alternatives considered (kept as possibilities if the eval shows a need):** The AI may move the rules verdict by at most one band (a rules decline can become an external check but never an approve, and the other way round); limits the damage from one bad answer. The AI may only add risk (it can turn an approve into a check or decline, never the reverse); safest, but gives up the AI's main gain of approving real shoppers the rules flag, like the traveler in B-FR-01.
- **Affects:** `design/FRAUD_DECISION_DRAFT.md`.

### D-027: Fraud eval set is built a few cases at a time
- **Date:** 2026-12-04 · **Where:** vscode · **Status:** Accepted
- **Decision:** The labeled fraud eval set grows incrementally (the owner adds cases most days) in `design/evals/FRAUD_EVAL_SET.md`, instead of being generated in one go. Each case has an ID, the date added, the order, and the true label (fraud or legit).
- **Why:** Good cases, especially the ones the rules get wrong, take thought to write; a large generated set would mostly repeat easy cases. Live runs already turned up useful ones (B-FR-01, B-FR-02, the two-laptop gift buyer).
- **Alternatives considered:** Generating about 200 synthetic orders at once (the original plan in the draft).
- **Affects:** `design/evals/FRAUD_EVAL_SET.md`, `design/FRAUD_DECISION_DRAFT.md`.

### D-028: Sending buyer details to Jev is accepted for the POC; production privacy deferred
- **Date:** 2026-12-04 · **Where:** vscode · **Status:** Accepted
- **Decision:** Names, emails and addresses go to Jev as-is. The POC uses only synthetic data, so this is acceptable; a data processing agreement or masking is a production concern, not a priority for the prototype.
- **Why:** Noted, low priority for the prototype.
- **Alternatives considered:** Masking now (e.g. send the email domain and a "looks random" flag instead of the address).
- **Affects:** `design/FRAUD_DECISION_DRAFT.md`.

### D-029: The Python app loads python/.env at startup
- **Date:** 2026-12-04 · **Where:** vscode · **Status:** Accepted
- **Decision:** `Settings.from_env()` loads `python/.env` before reading the environment; a variable already set in the shell wins. `python-dotenv` becomes a core dependency. Settings built in code (the tests) ignore both, so tests stay on the offline stub (D-023).
- **Why:** Setting `DECISION_BACKEND=jev` in `.env` had no effect: only the Jev client loaded `.env`, and only for the API key. One file to switch backends is what the owner expected.
- **Alternatives considered:** Exporting the variables in the shell each time; making the tests follow `.env` (they would start making paid calls and stop being deterministic). A one-off run of the tests against live Jev (19 calls, all passing; step 8's re-rank scores fell below the 0.6 confidence cut 10 times in 29) used a throwaway pytest plugin instead.
- **Affects:** `python/src/agentic_checkout/config.py`, `decisions/jev.py`, `pyproject.toml`, `python/README.md`. The Java side does not load `java/.env` yet.

### D-030: Version B verdict: AI only where it earned it; Version C puts an agent inside a harness
- **Date:** 2026-12-07 · **Where:** chat · **Status:** Accepted
- **Decision:** Version B closes with AI in only a few cases, always as a hybrid with the legacy rules as the fallback: fraud (step 2, adopted) and likely recommendations (step 8) for new shoppers and new products, pending the offline basket test. Routing exceptions (step 6), the email template (step 7) and "find savings" are not pursued in Version B and stay code. Version C tests the opposite approach: an agent runs all eight steps, with the existing code wrapped around it as its harness (the agent proposes each move; the harness checks it, carries it out, and falls back to the rules).
- **Why:** After the scorecard, deterministic rules and plain code were cheaper, faster and easier to audit everywhere except fraud and the cold-start part of recommendations. The owner chose to close Version B on that result and move to the full-agent contrast rather than score every remaining candidate first. "Only a few cases, so the verdict is hybrid" is the qualifier the owner asked for, since step 8 is likely hybrid too.
- **Alternatives considered:** Saying only fraud earned AI (contradicted the step 8 analysis). Scoring steps 6, 7 and "find savings" one by one before closing Version B (deferred; they can come back as candidates later).
- **Affects:** `design/ARCHITECTURE.md` (candidate verdicts, new "Version B verdict"), `article/part2-substack.md` and the LinkedIn editions.

### D-031: Prepare the repo to be made public (read-only)
- **Date:** 2026-12-07 · **Where:** chat · **Status:** Accepted
- **Decision:** Before the repo is made public: the article's three editions live in `article/` (Substack, LinkedIn article, LinkedIn post; `article/part2-draft.md` became `part2-substack.md` and `article/fraud-decision.md` became `notes-fraud-decision.md`); the top-level README says plainly where the code is behind the design; the eval set states that every persona is invented. The code itself is not regenerated in this change.
- **Why:** A reader arriving from the article should find the design, the reasoning and the article in one place, and should not mistake the first-draft code (broad fraud question, AI-chosen action, held-for-review, AI address check) for the current design. A history scan found no secrets: the `.env.example` files hold empty keys and a labeled dev-only AP2 key, and no `.env` was ever committed. Test emails on real domains (gmail.com) are kept as written so the recorded live scores still match their inputs.
- **Alternatives considered:** Regenerating the code before going public (bigger change; the owner runs both samples first and code is generated from the design later). Replacing the gmail.com test emails with example.com (would make the recorded Jev scores refer to inputs that no longer exist).
- **Affects:** `README.md`, `article/`, `design/evals/FRAUD_EVAL_SET.md`, `design/LOCAL_SHOP.md`, `java/README.md`, `python/README.md`.

### D-032: MIT for the code, CC BY 4.0 for the article and design
- **Date:** 2026-12-07 · **Where:** chat · **Status:** Accepted
- **Decision:** Source code (`java/`, `python/`, `web/`, `scripts/`) is MIT-licensed (`LICENSE`). The article and design documents are CC BY 4.0 (`LICENSE-docs.md`). The copyright line names the GitHub handle, asaraff26.
- **Why:** These are the most common choices for open code and open writing: anyone can reuse either, with credit. A software license fits prose poorly, so the writing gets a content license. AI-drafted text can carry the same license: Anthropic's consumer terms assign to the user whatever rights Anthropic has in outputs, and the U.S. Copyright Office's January 2025 report says AI assistance or AI material inside a larger human-authored work doesn't bar copyright. Purely AI-generated passages may not be copyrightable, so the license covers whatever protection exists. `LICENSE-docs.md` says parts were drafted with AI assistance and reviewed and edited by the author.
- **Alternatives considered:** Apache 2.0 for the code (adds a patent grant; more than a sample needs). One license for everything (MIT says nothing useful about prose). CC BY-NC (blocks commercial reuse, which the owner didn't ask for).
- **Affects:** `LICENSE`, `LICENSE-docs.md`, `README.md`, `java/README.md`, `python/README.md`, `java/pom.xml`, `python/pyproject.toml`.

### D-033: Go public from a new repo with rewritten history
- **Date:** 2026-12-08 · **Where:** chat · **Status:** Accepted
- **Decision:** The public repo is a new one, `asaraff26/agentic-checkout-poc`. Its history is the old repo's `main` (and this pull request's branch) with every commit's author and committer rewritten to `asaraff26 <asaraff26@users.noreply.github.com>`; file contents are unchanged. The old private repo `asaraff26/agentic-checkout` is kept as it is: still private, not archived, with its pull requests and discussions. The owner chose to keep both. (Where work happens: see D-034.) With GitHub's "Keep my email addresses private" setting turned on, merges made on github.com use the no-reply address from now on.
- **Why:** Nine squash-merge commits on `main` carried the owner's personal email, because github.com uses the account's primary email for merges made in the browser. The owner wants only the GitHub handle shown. Rewriting the old repo in place wasn't enough: GitHub keeps read-only references for pull requests #2 to #9 that still point at the old commits, and they would become public with the repo.
- **Alternatives considered:** Rewriting and force-pushing the old repo, then asking GitHub Support to purge the old pull request references (slower, depends on Support). Leaving history as it was and fixing only future commits (the email would stay public).
- **Affects:** Repository location, `CLAUDE.md`. Decision log entries before D-033 keep their original wording; pull request numbers in them (#1 to #10) refer to the private repo `asaraff26/agentic-checkout`.

### D-034: Work in the private repo, publish to the public one when satisfied
- **Date:** 2026-12-08 · **Where:** chat · **Status:** Accepted
- **Decision:** All work happens in the private repo `asaraff26/agentic-checkout`, through branches and pull requests as before. When the owner is satisfied with its `main`, `scripts/publish-to-public.sh` copies the files (not the commits) into a `publish/<date>` branch of the public repo `asaraff26/agentic-checkout-poc`, and the owner merges that as one pull request there. This replaces the line added to `CLAUDE.md` with D-033 that new work goes to the public repo.
- **Why:** The owner wants a place to try things, change their mind and keep the working discussions, and to publish only what has settled. The two repos have different histories (D-033), so commits can't be merged across; copying the tree of a `main` commit is simple, repeatable and carries no author emails. Each publish pull request names the private commit it came from.
- **Alternatives considered:** Working in the public repo directly (exposes work in progress). Cherry-picking commits across (fails often with unrelated histories and would carry commit authors over). Copying files by hand (easy to miss a deletion or a renamed file).
- **Affects:** `CLAUDE.md`, `scripts/publish-to-public.sh`. D-033 itself (the public repo and its rewritten history) stands.

## Open items noticed while writing this log

- ~~**Tax rounding differs between the implementations.**~~ Resolved by D-025. On an exact half cent (6.25% of $1,338.00 = $83.625), Java's `Math.round` gave $83.63 (half up) and Python's `round()` gave $83.62 (half to even).

- `design/LOCAL_SHOP.md` (Rules) said a non-US IP country makes the fraud check "hold or decline" the order. Since D-011 there is no hold: an unclear score goes to the external risk check. The doc now follows D-011 (D-031); the code still holds for review until it is regenerated from the design.
