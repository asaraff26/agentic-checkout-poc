"""HTTP app: one checkout core behind two front doors.

Run:  uvicorn agentic_checkout.app:app --reload   (docs at /docs)
"""
from __future__ import annotations

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from .cart import MemoryCartStore, MemoryOrderStore
from .config import Settings
from .frontdoor import agent_acp, human, web_shop
from .orchestrator import CheckoutOrchestrator


def _shop_stores(settings: Settings):
    if settings.store_backend == "memory":
        return MemoryCartStore(), MemoryOrderStore()
    if settings.store_backend == "dynamodb":
        from .aws_store import dynamo_stores  # needs the [aws] extra
        return dynamo_stores(settings.dynamo_table)
    raise ValueError(f"STORE_BACKEND must be memory or dynamodb, not {settings.store_backend!r}")


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or Settings.from_env()
    orchestrator = CheckoutOrchestrator(settings)
    api = FastAPI(title="Agentic checkout POC", version="0.1.0")
    api.state.orchestrator = orchestrator
    api.include_router(human.router(orchestrator))
    api.include_router(agent_acp.router(orchestrator))
    api.include_router(web_shop.router(orchestrator, *_shop_stores(settings)))  # local shop page at /

    @api.exception_handler(NotImplementedError)
    def not_implemented(_: Request, err: NotImplementedError) -> JSONResponse:
        return JSONResponse(status_code=501, content={"detail": str(err)})

    @api.get("/health")
    def health() -> dict:
        return {"status": "ok", "implementation": "python", "version": settings.version.value,
                "decision_backend": settings.decision_backend, "store_backend": settings.store_backend}

    return api


app = create_app()
