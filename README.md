# agentic-checkout

A prototype that turns a legacy 8-step e-commerce checkout into an AI-native one, one step at a time, and uses AI only where it earns its place on accuracy, latency and cost.

It is the working material for the article *Agents in the Wild, Part 2* ([article/](article/)). The short version of the result: AI earned a place in only a few cases, always as a hybrid with the legacy rules as the fallback. Everything else is better served by rules and plain code.

## How the repo is organized

The design in [`design/`](design/) is the source of truth. The Java and Python projects are two implementations of it, generated from the design and changed to match when the design changes.

```
design/
  ARCHITECTURE.md          target design: checkout flow, agent front door, AI candidates and scorecard (Mermaid)
  LEGACY_ARCHITECTURE.md   Version A: human-only checkout, all rules, no AI
  ORDER_MODEL.md           order lifecycle, refund on error, recovery job, order store
  FRAUD_DECISION_DRAFT.md  Version B, step 2: the AI fraud decision
  LOCAL_SHOP.md            local shop page into the checkout: JSON API, cart and order stores
  DECISIONS.md             decision log: every decision, why, and what else was considered
  evals/                   labeled eval sets (fraud)
  tests/                   design-level test cases (Given / When / Then)
article/                   the companion article: Substack and LinkedIn editions
java/                      Java 25, Maven, no runtime dependencies, JUnit 5
python/                    Python 3.11+, FastAPI, pydantic, pytest
web/shop.html              the local shop page, served by both implementations
scripts/                   AWS Emulator environment, tmux dev layout, publish to the public repo
CLAUDE.md                  working rules for the AI assistants that helped build this repo
```

## The versions

| Version | What it is | Design | Code |
|---|---|---|---|
| A | Legacy baseline: the 8 steps as fixed rules, no AI | Complete | Runs in both |
| B | Same deterministic checkout; AI only answers questions inside a step, code decides | Complete for fraud (step 2) and address (step 3); step 8 waiting on its offline test | Runs in both on an offline stub; live Jev calls in Python only |
| C | An agent runs all eight steps, with the existing code as its harness | Next | Placeholder |
| D | Agent front door: an AI shopping agent checks out over ACP with AP2 mandates | Outline | Runs in both (simplified protocol shapes) |

### Where the code is behind the design

The code was first written from an earlier draft of the design and has not been regenerated yet. Until it is, these differ:

| Area | Design (current) | Code (today) |
|---|---|---|
| Fraud check, step 2 | Narrow yes/no questions; an "any one fails" gate in code; unclear orders go to an external risk check ([D-021](design/DECISIONS.md), [D-011](design/DECISIONS.md)) | One broad `fraudulent` question plus an AI-chosen action; unclear orders are "held for review" |
| Address check, step 3 | Address lookup API, no AI | An AI question for the unclear address |
| Order lifecycle | Saved as *Charged* after payment; recovery job every five minutes ([ORDER_MODEL.md](design/ORDER_MODEL.md)) | Refund on error is in place; no *Charged* state or recovery job yet |
| Jev client | Both implementations | Python only; Java uses the offline stub |

## Quick start

No API keys are needed: both implementations default to an offline decision stub and in-memory stores.

Java:

```bash
cd java
mvn test
mvn -q compile exec:java -Dexec.args="500 B"
```

Python:

```bash
cd python
python -m venv .venv && source .venv/bin/activate
pip install -e ".[dev]"
pytest
python -m agentic_checkout.simulate --orders 500 --version B
```

Details for each, including live Jev calls in Python, are in [`java/README.md`](java/README.md) and [`python/README.md`](python/README.md).

## Local shop

A local web page with a small cart that goes into the checkout and shows what each of the eight steps did. Both implementations serve the same page and API ([design/LOCAL_SHOP.md](design/LOCAL_SHOP.md)). Carts and orders are in memory, or in DynamoDB on the local [AWS Emulator](https://docs.aws.amazon.com/emulator/latest/userguide/getting-started.html) with `STORE_BACKEND=dynamodb` (Java: build with `mvn -Paws`).

```bash
cd python && uvicorn agentic_checkout.app:app        # http://127.0.0.1:8000/
cd java && mvn -q compile exec:java -Dexec.mainClass=io.github.asaraff26.checkout.web.ShopServer   # http://127.0.0.1:8080/
```

The DynamoDB stores refuse to start unless `AWS_ENDPOINT_URL` points at an emulator; `source scripts/aws-emulator-env.sh` sets it and unsets any real AWS credentials.

## Test data

Everything here is synthetic: invented shoppers, emails and addresses, payment tokens such as `tok_fail_web`, and no card numbers. Nothing calls real payment, risk or email services.

## Viewing the diagrams

GitHub renders the Mermaid diagrams in `design/` directly. In VS Code, install the "Markdown Preview Mermaid Support" extension and open the Markdown preview.

## License

- Code (`java/`, `python/`, `web/`, `scripts/`): [MIT](LICENSE).
- Article and design documents: [CC BY 4.0](LICENSE-docs.md).
