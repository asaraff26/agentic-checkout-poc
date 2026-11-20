"""Jev (TypeSafe) decision client.

NOT YET RUN against the live API. It follows the call shape in the project's
jev_sample_sdk.py: client.system_one(model, state, questions) with Noul / Choice / Score
questions, answers under response.answers[name], and token counts under response.usage.
Check the answer field names on the first real call.

Setup: pip install -e ".[jev]" and set TYPESAFE_API_KEY.
"""
from __future__ import annotations

import json

from .base import Answer, DecisionResult, Kind, Question, Usage


class JevDecisionClient:
    name = "jev"

    def __init__(self, model: str = "jev-latest") -> None:
        try:
            from typesafe_sdk import Choice, Noul, Score, TypeSafeClient
        except ImportError as err:  # pragma: no cover
            raise RuntimeError('Jev backend needs: pip install -e ".[jev]"') from err
        self._types = {Kind.NOUL: Noul, Kind.CHOICE: Choice, Kind.SCORE: Score}
        self._client = TypeSafeClient()  # created once; reads TYPESAFE_API_KEY
        self._model = model

    def ask(self, state: str, questions: dict[str, Question], facts: dict | None = None) -> DecisionResult:
        sdk_questions = {
            name: self._types[q.kind](instructions=q.instructions, criteria=q.criteria)
            for name, q in questions.items()
        }
        # TODO: pass a request timeout once the SDK option is confirmed; step 2 is on the critical path.
        response = self._client.system_one(model=self._model, state=state, questions=sdk_questions)
        raw = json.loads(response.model_dump_json())["answers"]
        answers = {name: self._parse(questions[name], raw[name]) for name in questions}
        usage = Usage(response.usage.input_tokens, response.usage.output_tokens)
        return DecisionResult(answers=answers, usage=usage, source=self.name)

    @staticmethod
    def _parse(question: Question, raw: dict) -> Answer:
        if question.kind is Kind.NOUL:
            p = float(raw["noul"])
            return Answer(p >= 0.5, abs(p - 0.5) * 2, {"true": p, "false": 1 - p})
        if question.kind is Kind.CHOICE:
            probabilities = raw.get("probabilities", {})
            value = max(probabilities, key=probabilities.get)
            return Answer(value, float(raw.get("confidence", probabilities[value])), probabilities)
        return Answer(float(raw["score"]), float(raw.get("confidence", 0.0)))
