from __future__ import annotations

from ..config import Settings
from .base import Answer, DecisionClient, DecisionResult, Kind, Question, Usage
from .stub import StubDecisionClient

__all__ = [
    "Answer", "DecisionClient", "DecisionResult", "Kind", "Question", "Usage",
    "StubDecisionClient", "build_decision_client",
]


def build_decision_client(settings: Settings) -> DecisionClient:
    if settings.decision_backend == "jev":
        from .jev import JevDecisionClient

        return JevDecisionClient()
    return StubDecisionClient()
