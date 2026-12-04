"""The decision-task contract.

A step that needs judgment sends one state (plain text or a JSON object) plus named, typed questions
and gets typed answers back. This mirrors Jev's system_one(state, questions) call,
so any model that can answer the three question types can sit behind it.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from enum import Enum
from typing import Protocol


class Kind(str, Enum):
    NOUL = "noul"      # true/false, value is a bool, probabilities["true"] is P(true)
    CHOICE = "choice"  # one of the criteria keys
    SCORE = "score"    # a number on the scale described by the criteria


@dataclass(frozen=True)
class Question:
    kind: Kind
    instructions: str
    criteria: dict[str, str] | list[str]


@dataclass
class Answer:
    value: bool | str | float
    confidence: float
    probabilities: dict[str, float] = field(default_factory=dict)


@dataclass
class Usage:
    input_tokens: int = 0
    output_tokens: int = 0


@dataclass
class DecisionResult:
    answers: dict[str, Answer]
    usage: Usage
    source: str


class DecisionClient(Protocol):
    name: str

    def ask(
        self,
        state: str | dict,
        questions: dict[str, Question],
        facts: dict | None = None,
    ) -> DecisionResult:
        """Answer every question about `state`.

        `facts` is the same information as structured data. A real model ignores it;
        the offline stub uses it. Raise on timeout or error: the caller falls back to rules.
        """
        ...
