"""Step 8: recommendations. The strongest AI candidate in the flow.

The existing recommender produces a shortlist. Version B re-ranks it with one Score
question per candidate; version A keeps the recommender's own order.
The result is a list of SKUs: a page shows it to a person, the agent door returns it as data.
"""
from __future__ import annotations

from ..decisions import Kind, Question
from ..domain import Order
from ..services import CATALOG
from .base import StepContext

NAME = "8_recommendations"

SCALE = ["0: irrelevant", "1: weak fit", "2: plausible", "3: good fit", "4: obvious next purchase"]


def run(order: Order, ctx: StepContext) -> str:
    shortlist = ctx.services.recommender.shortlist(order)
    questions = {
        f"rec:{sku}": Question(Kind.SCORE, f"How well does '{CATALOG[sku].name}' fit this customer's order?", SCALE)
        for sku in shortlist
    }
    bought = [line.name for line in order.request.lines]
    result = ctx.ask(f"The customer just bought: {bought}.", questions, {"bought": bought})
    if result is not None:
        shortlist = sorted(shortlist, key=lambda sku: -float(result.answers[f"rec:{sku}"].value))
    order.recommendations = shortlist[: ctx.settings.recommendation_count]
    return "re-ranked by ai" if result is not None else "recommender order"
