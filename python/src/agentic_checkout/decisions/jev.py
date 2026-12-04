"""Jev (TypeSafe) decision client.

Calls client.system_one(state, questions) with Noul / Choice / Score questions. Answers are
under response.answers[name] and token counts under response.usage (typesafe-sdk 0.7.x).

Setup: pip install -e ".[jev]" and put TYPESAFE_API_KEY in python/.env (see .env.example).
"""
from __future__ import annotations

import json

from ..config import ENV_FILE
from .base import Answer, DecisionResult, Kind, Question, Usage


class JevDecisionClient:
    name = "jev"

    # Pinned, not "jev-latest": thresholds are tuned against one model version, and the alias moves.
    MODEL = "jev-1.14.0"

    def __init__(self, model: str = MODEL, timeout_s: float = 1.0) -> None:
        try:
            from dotenv import load_dotenv
            from typesafe_sdk import Choice, Noul, RetryPolicy, Score, TypeSafeClient
        except ImportError as err:  # pragma: no cover
            raise RuntimeError('Jev backend needs: pip install -e ".[jev]"') from err
        load_dotenv(ENV_FILE)  # TYPESAFE_API_KEY, also when the client is built without Settings.from_env()
        self._types = {Kind.NOUL: Noul, Kind.CHOICE: Choice, Kind.SCORE: Score}
        # timeout_s is the per-request HTTP limit. No retries: on the critical path a slow answer
        # is worth less than the rules answer right away, so the caller falls back instead.
        self._client = TypeSafeClient(model=model, timeout=timeout_s, retry=RetryPolicy(max_retries=0))
        self.model = model

    def ask(self, state: str | dict, questions: dict[str, Question], facts: dict | None = None) -> DecisionResult:
        sdk_questions = {
            name: self._types[q.kind](instructions=q.instructions, criteria=q.criteria)
            for name, q in questions.items()
        }
        response = self._client.system_one(state=state, questions=sdk_questions)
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
