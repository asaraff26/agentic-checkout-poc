"""HTTP app: one checkout core behind two front doors.

Run:  uvicorn agentic_checkout.app:app --reload   (docs at /docs)
"""
from __future__ import annotations

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from .config import Settings
from .frontdoor import agent_acp, human
from .orchestrator import CheckoutOrchestrator


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or Settings.from_env()
    orchestrator = CheckoutOrchestrator(settings)
    api = FastAPI(title="Agentic checkout POC", version="0.1.0")
    api.state.orchestrator = orchestrator
    api.include_router(human.router(orchestrator))
    api.include_router(agent_acp.router(orchestrator))

    @api.exception_handler(NotImplementedError)
    def not_implemented(_: Request, err: NotImplementedError) -> JSONResponse:
        return JSONResponse(status_code=501, content={"detail": str(err)})

    @api.get("/health")
    def health() -> dict:
        return {"status": "ok", "version": settings.version.value, "decision_backend": settings.decision_backend}

    return api


app = create_app()
