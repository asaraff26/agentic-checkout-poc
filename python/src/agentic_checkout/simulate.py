"""Run synthetic orders through the checkout and print the scorecard.

    python -m agentic_checkout.simulate --orders 500 --version B
    python -m agentic_checkout.simulate --orders 500 --version A
"""
from __future__ import annotations

import argparse
from collections import defaultdict
from dataclasses import replace

from .config import Settings
from .domain import Channel, Order, OrderStatus, Version
from .orchestrator import CheckoutOrchestrator
from .synthetic import make_orders


def scorecard(results: list[tuple[Order, bool]], settings: Settings) -> dict:
    n = len(results)
    stopped = (OrderStatus.DECLINED, OrderStatus.IN_REVIEW)
    flagged = [(o, fraud) for o, fraud in results if o.status in stopped]
    true_pos = sum(1 for _, fraud in flagged if fraud)
    total_fraud = sum(1 for _, fraud in results if fraud)
    tokens_in = sum(o.tokens_in for o, _ in results)
    tokens_out = sum(o.tokens_out for o, _ in results)
    cost = (tokens_in * settings.price_in_per_million + tokens_out * settings.price_out_per_million) / 1e6

    per_step: dict[str, list[int]] = defaultdict(lambda: [0, 0, 0])  # calls, tokens_in, fallbacks
    for order, _ in results:
        for record in order.trace:
            if record.ai_used:
                per_step[record.step][0] += 1
                per_step[record.step][1] += record.tokens_in
                per_step[record.step][2] += int(record.ai_fallback)

    return {
        "orders": n,
        "agent_share": sum(1 for o, _ in results if o.request.channel is Channel.AGENT) / n,
        "confirmed_rate": sum(1 for o, _ in results if o.status is OrderStatus.CONFIRMED) / n,
        "review_rate": sum(1 for o, _ in results if o.status is OrderStatus.IN_REVIEW) / n,
        "fraud_precision": true_pos / len(flagged) if flagged else 0.0,
        "fraud_recall": true_pos / total_fraud if total_fraud else 0.0,
        "tokens_in_per_order": tokens_in / n,
        "tokens_out_per_order": tokens_out / n,
        "cost_per_order": cost / n,
        "cost_per_million_orders": cost / n * 1e6,
        "per_step": dict(per_step),
    }


def run(orders: int, version: Version, seed: int = 7, settings: Settings | None = None) -> dict:
    settings = replace(settings or Settings.from_env(), version=version)
    orchestrator = CheckoutOrchestrator(settings)
    results = [(orchestrator.run(request), fraud) for request, fraud in make_orders(orders, settings, seed)]
    return scorecard(results, settings)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--orders", type=int, default=500)
    parser.add_argument("--version", choices=["A", "B", "C"], default="B")
    parser.add_argument("--seed", type=int, default=7)
    args = parser.parse_args()

    settings = Settings.from_env()
    card = run(args.orders, Version(args.version), args.seed, settings)
    print(f"Version {args.version}, {card['orders']} synthetic orders, decision backend: {settings.decision_backend}")
    print(f"  agent share          {card['agent_share']:.1%}")
    print(f"  confirmed            {card['confirmed_rate']:.1%}")
    print(f"  held for review      {card['review_rate']:.1%}")
    print(f"  fraud precision      {card['fraud_precision']:.1%}")
    print(f"  fraud recall         {card['fraud_recall']:.1%}")
    print(f"  tokens in / order    {card['tokens_in_per_order']:.0f}")
    print(f"  tokens out / order   {card['tokens_out_per_order']:.0f}")
    print(f"  cost / order         ${card['cost_per_order']:.7f}")
    print(f"  cost / 1M orders     ${card['cost_per_million_orders']:,.2f}")
    for step, (calls, tokens, fallbacks) in sorted(card["per_step"].items()):
        print(f"  {step:<22} {calls} AI calls, {tokens / max(calls, 1):.0f} tokens in per call, {fallbacks} fallbacks")
    if settings.decision_backend == "stub":
        print("  note: stub backend. Token counts are estimates and fraud scores are rules, not a model.")


if __name__ == "__main__":
    main()
