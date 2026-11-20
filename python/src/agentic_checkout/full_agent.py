"""Version C: a full LLM agent drives the checkout, calling each step as a tool.

Placeholder. It exists as a contrast case, to measure what "fully agentic" costs
on a workflow that is mostly rules (design estimate: ~30,000 input and ~1,500 output
tokens per order).

Plan:
  1. Expose the eight step functions in `steps/` as tools (name, description, JSON schema).
  2. Run an agent loop: the model picks the next tool until the order is confirmed or failed.
  3. Keep the same guard rails as code: charge idempotency, mandate checks, compensation.
  4. Record tokens per turn into Order.trace so the scorecard compares A / B / C like for like.
"""
from __future__ import annotations

from .domain import CheckoutRequest, Order


class FullAgentCheckout:
    def run(self, request: CheckoutRequest) -> Order:
        raise NotImplementedError("Version C (full agent) is not implemented yet. See full_agent.py.")
