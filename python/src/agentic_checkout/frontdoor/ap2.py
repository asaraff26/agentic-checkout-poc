"""AP2 mandate checks: proof that a human approved this purchase.

Simplified for the POC. Real AP2 mandates are signed verifiable credentials; here the
signature is an HMAC with a dev-only key so the checks (signature, merchant, amount,
expiry) can be exercised end to end. Swap `sign`/`_signature_ok` for real credential
verification (AP2 sample code) before trusting anything.
"""
from __future__ import annotations

import hashlib
import hmac
from datetime import datetime, timezone

from ..domain import Mandate


def _payload(m: Mandate) -> bytes:
    expires = m.expires_at.astimezone(timezone.utc).isoformat()
    parts = [m.type, m.merchant_id, str(m.max_amount_cents), m.currency, expires, str(m.human_present)]
    return "|".join(parts).encode()


def sign(mandate: Mandate, key: str) -> Mandate:
    """Test helper: plays the user's device / credentials provider."""
    signature = hmac.new(key.encode(), _payload(mandate), hashlib.sha256).hexdigest()
    return mandate.model_copy(update={"signature": signature})


class MandateVerifier:
    def __init__(self, merchant_id: str, key: str) -> None:
        self.merchant_id = merchant_id
        self.key = key

    def _signature_ok(self, mandate: Mandate) -> bool:
        expected = hmac.new(self.key.encode(), _payload(mandate), hashlib.sha256).hexdigest()
        return hmac.compare_digest(expected, mandate.signature)

    def problems(self, mandate: Mandate | None, amount_cents: int, now: datetime | None = None) -> list[str]:
        """Empty list means the mandate covers this amount at this merchant right now."""
        if mandate is None:
            return ["agent order without a mandate"]
        now = now or datetime.now(timezone.utc)
        found = []
        if mandate.type not in ("cart", "intent"):
            found.append(f"unknown mandate type {mandate.type!r}")
        if not self._signature_ok(mandate):
            found.append("mandate signature invalid")
        if mandate.merchant_id != self.merchant_id:
            found.append("mandate is for a different merchant")
        if mandate.expires_at <= now:
            found.append("mandate expired")
        if amount_cents > mandate.max_amount_cents:
            found.append("amount exceeds mandate limit")
        if mandate.type == "cart" and not mandate.human_present:
            found.append("cart mandate requires the human to be present")
        return found
