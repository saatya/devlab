"""Shared test fixtures.

Testing strategy (the "test pyramid"):
- many fast UNIT tests (pure functions, pydantic rules, pandas summary)
- some API tests through FastAPI's TestClient with an in-memory SQLite DB
- a few INTEGRATION tests against real Postgres (marked `integration`, run in CI
  where a Postgres is available). SQLite ignores row locks (FOR UPDATE), so
  concurrency behaviour is only truly proven against Postgres. Be honest about
  what each test layer proves.
"""

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.pool import StaticPool

from app.config import Settings
from app.db import Base, build_session_factory
from app.main import create_app


@pytest.fixture
def client():
    app = create_app(Settings(database_url="sqlite://", log_level="WARNING"))
    with TestClient(app) as c:  # entering runs the lifespan (startup)
        # Swap in ONE shared in-memory DB (StaticPool) and create the tables.
        engine = create_engine("sqlite://", connect_args={"check_same_thread": False}, poolclass=StaticPool)
        Base.metadata.create_all(engine)
        app.state.engine = engine
        app.state.session_factory = build_session_factory(engine)
        yield c


@pytest.fixture
def seeded(client):
    for sku, price, stock in [("APL-1", "1.50", 100), ("BAN-2", "0.25", 5), ("CHR-3", "9.99", 0)]:
        r = client.post("/api/v1/products", json={"sku": sku, "name": sku, "unit_price": price, "stock": stock})
        assert r.status_code == 201, r.text
    return client
