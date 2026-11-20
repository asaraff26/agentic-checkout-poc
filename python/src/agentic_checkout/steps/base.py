"""Shared plumbing for the eight steps."""
from __future__ import annotations

import time
from dataclasses import dataclass, field

from ..config import Settings
from ..decisions import DecisionClient, DecisionResult, Question
from ..domain import Order, StepRecord, Version
from ..frontdoor.ap2 import MandateVerifier
from ..services import Services


class StepFailed(Exception):
    """A step could not complete. The orchestrator decides what to undo."""

    def __init__(self, reason: str) -> None:
        super().__init__(reason)
        self.reason = reason


@dataclass
class StepContext:
    settings: Settings
    services: Services
    mandates: MandateVerifier
    decisions: DecisionClient | None = None
    _ai: dict = field(default_factory=dict)

    def ask(self, state: str, questions: dict[str, Question], facts: dict) -> DecisionResult | None:
        """One AI decision task, or None when the rules should decide.

        None means: this is version A, or the call failed, or an answer was below the
        confidence threshold. Tokens are metered either way.
        """
        if self.settings.version is not Version.B or self.decisions is None:
            return None
        self._ai = {"ai_used": True, "ai_source": self.decisions.name}
        try:
            result = self.decisions.ask(state, questions, facts)
        except Exception:  # timeout, network, bad response: never break the checkout
            self._ai["ai_fallback"] = True
            return None
        self._ai["tokens_in"] = result.usage.input_tokens
        self._ai["tokens_out"] = result.usage.output_tokens
        if any(a.confidence < self.settings.min_confidence for a in result.answers.values()):
            self._ai["ai_fallback"] = True
            return None
        return result

    def record(self, order: Order, step: str, outcome: str, note: str, started: float) -> None:
        order.trace.append(
            StepRecord(
                step=step,
                outcome=outcome,
                note=note,
                latency_ms=(time.perf_counter() - started) * 1000,
                **self._ai,
            )
        )
        self._ai = {}
