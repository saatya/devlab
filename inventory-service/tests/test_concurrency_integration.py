"""Integration test: proves row locking prevents overselling. Needs REAL Postgres.

Run locally:
  docker compose up -d postgres            (from the repo root)
  INVENTORY_TEST_PG_URL=postgresql://app:app@localhost:5432/app pytest -m integration
Jenkins runs this against a throwaway Postgres sidecar in the build pod.
"""

import os
from concurrent.futures import ThreadPoolExecutor

import pytest
from fastapi.testclient import TestClient

from app.config import Settings
from app.db import Base
from app.main import create_app

PG_URL = os.getenv("INVENTORY_TEST_PG_URL")
pytestmark = [pytest.mark.integration, pytest.mark.skipif(not PG_URL, reason="INVENTORY_TEST_PG_URL not set")]


def test_twenty_buyers_ten_items_exactly_ten_succeed():
    app = create_app(Settings(database_url=PG_URL, log_level="WARNING"))
    with TestClient(app) as client:
        engine = app.state.engine
        Base.metadata.drop_all(engine)
        Base.metadata.create_all(engine)
        client.post("/api/v1/products", json={"sku": "HOT-1", "name": "hot", "unit_price": "1", "stock": 10})

        def buy(i: int) -> int:
            return client.post(
                "/api/v1/reservations",
                json={"order_id": f"o-{i}", "items": [{"sku": "HOT-1", "quantity": 1}]},
                headers={"Idempotency-Key": f"concurrency-{i:04d}"},
            ).status_code

        with ThreadPoolExecutor(max_workers=20) as pool:
            codes = list(pool.map(buy, range(20)))

        assert codes.count(201) == 10
        assert codes.count(409) == 10
        assert client.get("/api/v1/products/HOT-1").json()["stock"] == 0
