# Lab 3: Core Python, pandas and Pydantic

Branch: `feat/lab3-python-core`.

```bash
cd python-core
python3.13 -m venv .venv && source .venv/bin/activate
pip install pandas==3.1.2 pydantic==2.14.4 pydantic-settings==2.16.4
for f in lesson0*.py; do echo "== $f"; python "$f" | tail -1; done
```

Same method as Lab 2: read, predict, run, break, rewrite.

| Lesson | Key ideas | Where it shows up in inventory-service |
|---|---|---|
| 01 Basics & data structures | truthiness, slicing, list/dict/set/tuple, comprehensions, aliasing trap, `Counter`/`defaultdict`/`deque`, `match` | request parsing, grouping |
| 02 Functions & classes | keyword-only args, mutable default trap, closures, **decorators**, `lru_cache`, properties, `@dataclass(frozen=True)`, ABC vs `Protocol`, Enum | FastAPI routes ARE decorators; `get_settings` uses `lru_cache` |
| 03 Errors, generators, async | `raise ... from e`, context managers, generators, `asyncio.gather`, timeouts, `TaskGroup` | `get_session()` is a generator dependency; lifespan is an async context manager |
| 04 pandas | read_csv, missing data, vectorized columns, boolean masks, `groupby().agg()`, pivot, `resample`, `merge`, `np.select` | `app/reports.py` |
| 05 Pydantic | parsing + coercion, structured errors, field/model validators, `computed_field`, frozen models, `TypeAdapter`, settings from env, `SecretStr`, Decimal constraints | `app/schemas.py`, `app/config.py` |

## Python vs Java: the differences that bite

| | Java | Python |
|---|---|---|
| Types | checked at compile time | checked at runtime; type hints are for tools (mypy, Pydantic, your IDE) |
| Missing value | `null`, `Optional` | `None`, `X | None` |
| Immutability | `final`, records | tuples, `frozen=True` dataclasses/models |
| Interfaces | `interface` | `Protocol` (structural) or `ABC` (nominal) |
| Concurrency | threads (now virtual threads) | `asyncio` for I/O; threads limited by the GIL for CPU work (free-threaded builds exist since 3.13 but aren't the default); processes for CPU |
| Packaging | Maven + pom.xml | pip + requirements.txt / pyproject.toml |

## pandas 3 specifics (released January 2026)

- **Copy-on-Write is always on.** `df2 = df[df.x > 1]; df2["y"] = 0` never changes `df`. Chained assignment like `df[df.x > 1]["y"] = 0` silently does nothing useful. Use `df.loc[mask, "y"] = 0` or `df = df.assign(...)`.
- **String columns have a dedicated `str` dtype** instead of `object`. Code that checks `dtype == object` must change.
- If you read older tutorials, these two points are where they'll mislead you.

## Exercises
1. Lesson 02: write a `@timed` decorator that logs how long a function took, and a `@validate_positive` decorator that rejects negative numeric arguments.
2. Lesson 03: write a generator that reads a large CSV in chunks of 1,000 rows with `pd.read_csv(..., chunksize=1000)` and yields per-chunk error counts. Why is this better than loading the whole file?
3. Lesson 04: add a column `hour` and produce a table of p95 latency per API per hour. Then find the consumer with the worst error rate.
4. Lesson 05: model a Kubernetes `Deployment` subset (name, replicas 1–50, containers with image that must contain `:` and not end with `:latest`) and validate the YAML files in `k8s/apps/base` with it (use `yaml.safe_load_all`).

## Explain it out loud
- Why is `def f(x=[])` a bug?
- What does `yield` do inside FastAPI's `get_session` dependency, and when does the code after it run?
- Why is `df.groupby(...).agg(...)` faster than a Python loop over rows?
- What's the difference between `field_validator` and `model_validator`?
