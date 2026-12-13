# Lab 5: FastAPI inventory-service

Branch: `feat/lab5-inventory`. Python service, read like a senior engineer would.

## Run it

```bash
cd inventory-service
python3.13 -m venv .venv && source .venv/bin/activate
pip install -r requirements-dev.txt
pytest                              # 16 pass, 1 skipped (the Postgres integration test)
ruff check .                        # lint + security rules
uvicorn app.main:create_app --factory --reload --port 8000
```

Open http://localhost:8000/docs. FastAPI generates this OpenAPI page from your type hints and Pydantic models; try every endpoint there. Without `INVENTORY_DATABASE_URL` it uses a local SQLite file, so create the tables first: `alembic upgrade head`.

Against the real Postgres from Lab 4:
```bash
export INVENTORY_DATABASE_URL=postgresql://inventory@localhost:5432/inventory
alembic upgrade head
uvicorn app.main:create_app --factory --port 8000
INVENTORY_TEST_PG_URL=$INVENTORY_DATABASE_URL pytest -m integration   # the concurrency proof
```

## Architecture: why the code is split this way

```
HTTP request
  → observability.RequestContextMiddleware   request id, timing, access log, metrics
  → routers/api.py         parse + validate (Pydantic), call the service, shape the response
  → services.py            business rules + transaction boundary; raises domain errors
  → models.py (SQLAlchemy) tables, constraints
  → PostgreSQL
errors.py turns domain errors into RFC 9457 problem+json responses
```

The **dependency rule**: arrows only point down. `services.py` never imports FastAPI. That's why you can unit-test it, call it from the nightly CronJob (`report_job.py`), or from a message consumer later without changing it.

## File-by-file: decisions and the reasoning

**`config.py`**: `pydantic-settings` reads `INVENTORY_*` env vars, validates them, fails at startup if wrong. The validator rewrites `postgresql://` to `postgresql+psycopg://` because the CloudNativePG secret gives the generic form and we use the psycopg 3 driver. Tested in `test_settings_rewrites_postgres_driver`.

**`db.py`**: one engine per process (owns the pool), one session per request. `get_session` is a generator dependency: code after `yield` runs after the response, so the session is always closed, and rolled back on error. `pool_pre_ping` survives database failovers; `pool_timeout=5` fails fast instead of hanging.

**`models.py`**: constraints live in the database (`UNIQUE sku`, `CHECK stock >= 0`, `UNIQUE idempotency_key`). Code can have bugs; constraints are the last line of defence. The line price is copied into `reservation_lines` because prices change and history must not.

**`schemas.py`**: the API contract, separate from the tables. `extra="forbid"` rejects unknown fields (catches client typos). `Annotated` types (`Sku`, `PositiveQty`) define a rule once. A `model_validator` enforces a rule across fields (no duplicate SKUs). `computed_field` adds `total` to the JSON. `Page[T]` is a generic.

**`services.py`**: the interesting part.
- `create_product` inserts and relies on the UNIQUE constraint, catching `IntegrityError`. "Check if exists, then insert" has a race between two pods; the constraint doesn't.
- `reserve()`:
  1. **Idempotency**: look up the `Idempotency-Key`. Seen before with the same order → return the stored result (HTTP 200). Same key, different order → 409, because that's a client bug.
  2. **Lock rows in sorted order** (`SELECT ... FOR UPDATE ORDER BY sku`) so two requests can't both read "stock = 1", and can't deadlock.
  3. **All or nothing**: check every line first, then write. Any shortage → rollback, 409 with details.
  4. If two retries with the same key race past step 1, the UNIQUE constraint makes one fail; we catch it and return the winner's result.
- `release()` is **idempotent**: releasing twice is fine. That matters because order-service may retry it.

**`reports.py`**: pandas for batch analytics, kept as **pure functions** (`summarize_reservations(df)`) so they're testable without a database. Money stays `Decimal` even inside pandas (`.map(Decimal)`), so `"2.30"` never becomes `2.3000000000000003`.

**`observability.py`**: JSON logs with a request id (a `ContextVar` makes it per-request even with async). A Prometheus histogram labelled by **route template** (`/api/v1/products/{sku}`), never the raw path, or every SKU would become a separate time series ("cardinality explosion").

**`routers/api.py`**: thin. Liveness (`/livez`) never touches the DB: if the DB is down, restarting every pod makes things worse. Readiness (`/readyz`) does check the DB, so a pod that can't reach it just stops getting traffic.

**`main.py`**: an app **factory** so tests can build an app with a different database. `lifespan` creates the engine at startup and disposes it at shutdown (Kubernetes sends SIGTERM; uvicorn drains in-flight requests).

**Sync `def` endpoints, not `async def`**: SQLAlchemy here is synchronous; FastAPI runs `def` endpoints in a threadpool. Calling blocking code inside `async def` would freeze the event loop for everyone. Choose async end-to-end (async driver + `AsyncSession`) or sync end-to-end; mixing them is a classic production bug.

## Tests: what each layer proves (and what it doesn't)

| Test | Proves | Does NOT prove |
|---|---|---|
| `test_reports_unit.py` | pandas math, Decimal precision, day bucketing | anything about HTTP or SQL |
| `test_api.py` (SQLite in memory) | HTTP contract, validation, status codes, idempotent replay, all-or-nothing | row locking (SQLite ignores `FOR UPDATE`) |
| `test_concurrency_integration.py` (real Postgres) | 20 concurrent buyers can't oversell 10 items | behaviour under network partitions |

**Prove a test is useful**: delete `.with_for_update()` in `reserve()` and run the integration test. It fails with `assert 20 == 10`: overselling. Put it back. A test you've never seen fail might be testing nothing.

## Exercises (one PR each)
1. Add `GET /api/v1/reservations/{id}` (404 if missing) with tests.
2. Add **reservation expiry**: reservations older than N minutes that were never confirmed are released by a new CronJob entrypoint `python -m app.expire_job`. Write the pure selection function first and unit-test it.
3. Add an `X-API-Key` dependency that protects write endpoints; read allowed keys from settings as `list[SecretStr]`. Test 401 and 200. (In the real platform the API gateway does auth; this teaches FastAPI dependencies.)
4. Make `/api/v1/products` support `?q=` prefix search on name with a proper index. Show `EXPLAIN` before/after in the PR description.

## Explain it out loud
- Walk through what happens, line by line, when the same reservation request arrives twice 5 ms apart on two different pods.
- Why is `/livez` dumb and `/readyz` smart?
- What does the `Idempotency-Key` protect against that a database transaction alone does not? (A client that never got the response and retries.)
