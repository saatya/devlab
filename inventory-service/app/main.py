"""Application factory.

WHY a factory (create_app) instead of a module-level `app = FastAPI()`?
Tests can build a fresh app with a different database. Same reason Spring has profiles.
"""

import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI
from prometheus_client import make_asgi_app

from app.config import Settings, get_settings
from app.db import build_engine, build_session_factory
from app.errors import register_error_handlers
from app.observability import RequestContextMiddleware, configure_logging
from app.routers.api import api, health

log = logging.getLogger(__name__)


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or get_settings()
    configure_logging(settings.log_level)

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        # Runs once at startup ...
        engine = build_engine(settings.database_url)
        app.state.engine = engine
        app.state.session_factory = build_session_factory(engine)
        log.info("started", extra={"app": settings.app_name})
        yield
        # ... and once at shutdown (Kubernetes sends SIGTERM; uvicorn drains, then this runs).
        engine.dispose()
        log.info("stopped")

    app = FastAPI(title=settings.app_name, version="1.0.0", lifespan=lifespan)
    app.add_middleware(RequestContextMiddleware)
    register_error_handlers(app)
    app.include_router(health)
    app.include_router(api)
    app.mount("/metrics", make_asgi_app())  # Prometheus scrape endpoint
    return app

# Run with:  uvicorn app.main:create_app --factory --port 8000
