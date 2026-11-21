# agentic-checkout

POC: converting an 8-step e-commerce checkout to an agentic checkout, and measuring what the AI costs in tokens.

Design first: the design in [`design/`](design/) is the source of truth, and the Java and Python projects are two implementations of it. When the design changes, both change to match.

Status: **skeleton**. Both implementations run end to end with in-memory stand-ins and an offline decision stub. No real payments, no real customer data, no real model yet.

## Layout

```
design/
  ARCHITECTURE.md   target design: components, checkout flow, agent front door (Mermaid)
  LEGACY_ARCHITECTURE.md  legacy baseline: human-only checkout, all rules, no AI (Mermaid)
  ORDER_MODEL.md    Order fields, status lifecycle, Order store (in-memory cache now, persistent later)
  tests/            design-level test cases (Given / When / Then), e.g. LEGACY_HAPPY_PATH.md
java/               Java 25, Maven, no runtime dependencies, JUnit 5
python/             Python 3.11+, FastAPI, pydantic, pytest
```

A spec (contracts, rules that must always hold, AI decision points, acceptance criteria) will join `design/` once the architecture settles.

## What the POC compares

| Version | What it is | State |
|---|---|---|
| A | Baseline: the 8 steps as plain code, no AI | Runs in both |
| B | Same deterministic orchestrator, AI only as typed decision tasks at the judgment points | Runs in both on the offline stub |
| C | A full LLM agent drives the whole checkout | Placeholder in both |
| D | Agent front door: an AI shopping agent checks out over ACP sessions with AP2 mandates | Runs in both (simplified protocol shapes) |

## Quick start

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

Details for each are in [`java/README.md`](java/README.md) and [`python/README.md`](python/README.md).

## Viewing the diagrams

GitHub renders the Mermaid diagrams in `design/` directly. In VS Code, install the "Markdown Preview Mermaid Support" extension and open the Markdown preview.

## License

TBD
