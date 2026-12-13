"""API tests. Name tests as sentences: when they fail, the name tells you what broke."""

from app.config import Settings


def test_create_and_fetch_product_normalizes_sku(client):
    r = client.post("/api/v1/products", json={"sku": "abc-1", "name": " Widget ", "unit_price": "2.50", "stock": 3})
    assert r.status_code == 201
    assert r.json()["sku"] == "ABC-1"
    assert r.json()["name"] == "Widget"
    assert client.get("/api/v1/products/abc-1").json()["stock"] == 3


def test_duplicate_sku_returns_409_problem_json(seeded):
    r = seeded.post("/api/v1/products", json={"sku": "APL-1", "name": "x", "unit_price": "1", "stock": 1})
    assert r.status_code == 409
    assert r.headers["content-type"].startswith("application/problem+json")
    assert r.json()["title"] == "Conflict"


def test_validation_rejects_bad_input(client):
    r = client.post("/api/v1/products", json={"sku": "!!", "name": "", "unit_price": "-1", "stock": -5, "extra": 1})
    assert r.status_code == 422
    fields = {e["loc"][-1] for e in r.json()["detail"]}
    assert {"sku", "name", "unit_price", "stock", "extra"} <= fields


def test_pagination_is_ordered_and_counts_total(seeded):
    page = seeded.get("/api/v1/products?limit=2&offset=0").json()
    assert [p["sku"] for p in page["items"]] == ["APL-1", "BAN-2"]
    assert page["total"] == 3


def test_reservation_is_all_or_nothing(seeded):
    body = {"order_id": "o-1", "items": [{"sku": "APL-1", "quantity": 10}, {"sku": "BAN-2", "quantity": 6}]}
    r = seeded.post("/api/v1/reservations", json=body, headers={"Idempotency-Key": "key-00001"})
    assert r.status_code == 409
    assert r.json()["shortages"] == [{"sku": "BAN-2", "requested": 6, "available": 5}]
    # APL-1 must be untouched because the whole reservation was rolled back
    assert seeded.get("/api/v1/products/APL-1").json()["stock"] == 100


def test_reservation_happy_path_and_idempotent_replay(seeded):
    body = {"order_id": "o-2", "items": [{"sku": "APL-1", "quantity": 4}]}
    headers = {"Idempotency-Key": "key-00002"}
    first = seeded.post("/api/v1/reservations", json=body, headers=headers)
    again = seeded.post("/api/v1/reservations", json=body, headers=headers)
    assert first.status_code == 201
    assert again.status_code == 200
    assert first.json()["id"] == again.json()["id"]
    assert first.json()["total"] == "6.00"
    assert seeded.get("/api/v1/products/APL-1").json()["stock"] == 96  # reserved once, not twice


def test_same_key_different_order_is_rejected(seeded):
    h = {"Idempotency-Key": "key-00003"}
    items = [{"sku": "APL-1", "quantity": 1}]
    seeded.post("/api/v1/reservations", json={"order_id": "a", "items": items}, headers=h)
    r = seeded.post("/api/v1/reservations", json={"order_id": "b", "items": items}, headers=h)
    assert r.status_code == 409


def test_missing_idempotency_header_is_422(seeded):
    r = seeded.post("/api/v1/reservations", json={"order_id": "x", "items": [{"sku": "APL-1", "quantity": 1}]})
    assert r.status_code == 422


def test_release_returns_stock_and_is_idempotent(seeded):
    r = seeded.post("/api/v1/reservations", json={"order_id": "o-4", "items": [{"sku": "BAN-2", "quantity": 5}]},
                    headers={"Idempotency-Key": "key-00004"})
    rid = r.json()["id"]
    assert seeded.get("/api/v1/products/BAN-2").json()["stock"] == 0
    assert seeded.post(f"/api/v1/reservations/{rid}/release").json()["status"] == "RELEASED"
    assert seeded.post(f"/api/v1/reservations/{rid}/release").status_code == 200
    assert seeded.get("/api/v1/products/BAN-2").json()["stock"] == 5


def test_stock_cannot_go_negative(seeded):
    r = seeded.patch("/api/v1/products/BAN-2/stock", json={"delta": -6, "reason": "damaged"})
    assert r.status_code == 409


def test_reports(seeded):
    for i, (sku, qty) in enumerate([("APL-1", 2), ("APL-1", 3), ("BAN-2", 1)]):
        seeded.post("/api/v1/reservations", json={"order_id": f"o-{i}", "items": [{"sku": sku, "quantity": qty}]},
                    headers={"Idempotency-Key": f"report-key-{i}"})
    rep = seeded.get("/api/v1/reports/reservations").json()
    assert rep["units"] == 6
    assert rep["revenue"] == "7.75"  # 5*1.50 + 1*0.25
    assert rep["by_sku"][0] == {"sku": "APL-1", "units": 5, "orders": 2, "revenue": "7.50"}
    low = seeded.get("/api/v1/reports/low-stock?threshold=5").json()
    assert [x["sku"] for x in low] == ["CHR-3", "BAN-2"]


def test_probes_metrics_and_request_id(seeded):
    assert seeded.get("/livez").status_code == 200
    assert seeded.get("/readyz").json() == {"status": "ready"}
    r = seeded.get("/api/v1/products", headers={"x-request-id": "abc"})
    assert r.headers["x-request-id"] == "abc"
    metrics = seeded.get("/metrics/").text
    assert 'http_server_request_duration_seconds_count{method="GET",route="/api/v1/products",status="200"}' in metrics


def test_settings_rewrites_postgres_driver():
    s = Settings(database_url="postgresql://app:pw@db-rw:5432/app")
    assert s.database_url == "postgresql+psycopg://app:pw@db-rw:5432/app"


def test_report_job_runs_against_a_database(tmp_path, monkeypatch, capsys):
    from sqlalchemy import create_engine

    from app import config, report_job
    from app.db import Base

    db_url = f"sqlite:///{tmp_path / 'r.db'}"
    Base.metadata.create_all(create_engine(db_url))
    monkeypatch.setenv("INVENTORY_DATABASE_URL", db_url)
    config.get_settings.cache_clear()
    try:
        assert report_job.main() == 0
    finally:
        config.get_settings.cache_clear()
