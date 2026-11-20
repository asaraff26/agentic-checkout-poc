"""The deterministic checkout core: eight steps, fixed order, explicit compensation.

Both front doors end up here. AI never decides what runs next; it only answers
typed questions inside steps 2, 3, 6, 7 and 8 (version B).

Steps 1-6 are the critical path. Steps 7-8 run after the order is confirmed and
never roll it back.
"""
from __future__ import annotations

import time

from .config import Settings
from .decisions import DecisionClient, build_decision_client
from .domain import CheckoutRequest, FraudVerdict, Order, OrderStatus, Version
from .frontdoor.ap2 import MandateVerifier
from .full_agent import FullAgentCheckout
from .services import Services
from .steps import (
    StepContext, StepFailed,
    s1_checkout, s2_fraud, s3_tax_address, s4_charge,
    s5_entitlements, s6_fulfillment, s7_email, s8_recommendations,
)


class CheckoutOrchestrator:
    def __init__(
        self,
        settings: Settings | None = None,
        services: Services | None = None,
        decisions: DecisionClient | None = None,
    ) -> None:
        self.settings = settings or Settings()
        self.services = services or Services()
        if decisions is None and self.settings.version is Version.B:
            decisions = build_decision_client(self.settings)
        self.decisions = decisions
        self.mandates = MandateVerifier(self.settings.merchant_id, self.settings.ap2_dev_key)
        self._by_key: dict[str, Order] = {}  # idempotency: one order per key

    def run(self, request: CheckoutRequest) -> Order:
        key = request.idempotency_key
        if key and key in self._by_key:
            return self._by_key[key]  # replayed request: same order, no second charge
        if self.settings.version is Version.C:
            return FullAgentCheckout().run(request)

        ctx = StepContext(self.settings, self.services, self.mandates, self.decisions)
        order = s1_checkout.build(request)
        if key:
            self._by_key[key] = order

        self._critical_path(order, ctx)
        if order.status is OrderStatus.CONFIRMED:
            for step in (s7_email, s8_recommendations):
                try:
                    self._do(step, order, ctx)
                except Exception:  # already recorded; the order stands
                    pass
        return order

    def _critical_path(self, order: Order, ctx: StepContext) -> None:
        try:
            self._do(s1_checkout, order, ctx)
            self._do(s2_fraud, order, ctx)
        except StepFailed as err:
            return self._end(order, OrderStatus.DECLINED, err.reason)
        if order.fraud_verdict is FraudVerdict.DECLINE:
            return self._end(order, OrderStatus.DECLINED, "declined by fraud check")
        if order.fraud_verdict is FraudVerdict.REVIEW:
            # TODO: human review queue with a wait-for-callback, then resume at step 3.
            return self._end(order, OrderStatus.IN_REVIEW, "held for human review")

        try:
            self._do(s3_tax_address, order, ctx)
            self._do(s4_charge, order, ctx)
        except StepFailed as err:
            return self._end(order, OrderStatus.FAILED, err.reason)  # no money moved

        try:
            self._do(s5_entitlements, order, ctx)
        except StepFailed as err:
            self.services.payments.refund(order.charge_id)
            return self._end(order, OrderStatus.REFUNDED, err.reason)

        try:
            self._do(s6_fulfillment, order, ctx)
        except StepFailed as err:
            self.services.entitlements.revoke(order.id)
            order.entitlements = []
            self.services.payments.refund(order.charge_id)
            return self._end(order, OrderStatus.REFUNDED, err.reason)

        order.status = OrderStatus.CONFIRMED

    @staticmethod
    def _end(order: Order, status: OrderStatus, reason: str) -> None:
        order.status = status
        order.failure = reason

    @staticmethod
    def _do(step, order: Order, ctx: StepContext) -> None:
        started = time.perf_counter()
        try:
            note = step.run(order, ctx)
        except StepFailed as err:
            ctx.record(order, step.NAME, "failed", err.reason, started)
            raise
        except Exception as err:
            ctx.record(order, step.NAME, "skipped", repr(err), started)
            raise
        ctx.record(order, step.NAME, "ok", note or "", started)
