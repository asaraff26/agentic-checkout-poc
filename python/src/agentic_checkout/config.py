"""Settings for the POC. Everything has a default so it runs with no setup."""
from __future__ import annotations

import os
from dataclasses import dataclass
from pathlib import Path

from dotenv import load_dotenv

from .domain import Version

# python/.env (gitignored). Missing file: nothing is loaded.
ENV_FILE = Path(__file__).resolve().parents[2] / ".env"


@dataclass(frozen=True)
class Settings:
    version: Version = Version.B
    decision_backend: str = "stub"  # "stub" or "jev"
    merchant_id: str = "merchant_demo"
    currency: str = "USD"

    # Hard eligibility limit (step 2), in cents.
    max_order_cents: int = 500_000
    # Below this confidence an AI answer is ignored and the rules decide.
    min_confidence: float = 0.6
    # How many recommendations to return (step 8).
    recommendation_count: int = 4

    # Prices in dollars per million tokens, for the scorecard.
    price_in_per_million: float = 0.042  # Jev input (Oct 2026 figure from the design doc)
    price_out_per_million: float = 0.0   # Jev output is free

    # Where the local shop keeps carts and orders: "memory" or "dynamodb" (AWS Emulator; see aws_store.py).
    store_backend: str = "memory"
    dynamo_table: str = "agentic-checkout"

    # Dev-only key for signing test AP2 mandates. Real AP2 uses verifiable credentials.
    ap2_dev_key: str = "dev-only-not-a-secret"

    @classmethod
    def from_env(cls) -> "Settings":
        """Settings from the environment, after loading python/.env (D-029).

        Variables already set in the environment win over .env. Settings() built in code
        (as the tests do) ignores both, so tests stay on the offline stub.
        """
        load_dotenv(ENV_FILE)
        return cls(
            version=Version(os.getenv("CHECKOUT_VERSION", "B").upper()),
            decision_backend=os.getenv("DECISION_BACKEND", "stub").lower(),
            merchant_id=os.getenv("MERCHANT_ID", "merchant_demo"),
            ap2_dev_key=os.getenv("AP2_DEV_KEY", "dev-only-not-a-secret"),
            store_backend=os.getenv("STORE_BACKEND", "memory").lower(),
            dynamo_table=os.getenv("DYNAMO_TABLE", "agentic-checkout"),
        )
