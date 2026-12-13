"""Run: python lesson03_errors_generators_async.py
Exceptions, context managers, iterators/generators, typing, and asyncio.
"""

import asyncio
import contextlib
import json
import tempfile
import time
from collections.abc import Iterator
from pathlib import Path


# ---- 1. Exceptions: catch SPECIFIC ones, add context, keep the cause ----
class PaymentDeclined(Exception):
    def __init__(self, code: str, message: str) -> None:
        super().__init__(message)
        self.code = code


def parse_port(raw: str) -> int:
    try:
        port = int(raw)
    except ValueError as e:
        raise ValueError(f"invalid port {raw!r}") from e     # `from e` chains the cause
    if not 1 <= port <= 65535:
        raise ValueError(f"port out of range: {port}")
    return port


try:
    parse_port("abc")
except ValueError as e:
    assert isinstance(e.__cause__, ValueError)

try:
    raise PaymentDeclined("51", "insufficient funds")
except PaymentDeclined as e:
    assert e.code == "51"
else:
    raise AssertionError("else runs only if NO exception")
finally:
    pass  # always runs


# ---- 2. Context managers (`with`): guaranteed cleanup. Python's try-with-resources ----
class FakeConnection:
    open_count = 0

    def __enter__(self):
        FakeConnection.open_count += 1
        return self

    def __exit__(self, exc_type, exc, tb) -> bool:
        FakeConnection.open_count -= 1
        return False          # False = don't swallow the exception


with contextlib.suppress(RuntimeError), FakeConnection():
    raise RuntimeError("query failed")
assert FakeConnection.open_count == 0, "__exit__ ran despite the error"


@contextlib.contextmanager
def timer(results: dict):
    start = time.perf_counter()
    try:
        yield
    finally:
        results["ms"] = (time.perf_counter() - start) * 1000


r: dict = {}
with timer(r):
    sum(range(10_000))
assert r["ms"] >= 0

# Files: always with `with`, always pass encoding
with tempfile.TemporaryDirectory() as d:
    p = Path(d) / "orders.jsonl"
    p.write_text('{"id": 1, "amount": 10.5}\n{"id": 2, "amount": 4.25}\n', encoding="utf-8")
    with p.open(encoding="utf-8") as fh:
        amounts = [json.loads(line)["amount"] for line in fh]   # file objects iterate line by line
    assert sum(amounts) == 14.75


# ---- 3. Generators: produce values lazily, one at a time (constant memory) ----
def read_in_batches(items: list[int], size: int) -> Iterator[list[int]]:
    for i in range(0, len(items), size):
        yield items[i:i + size]          # pauses here until the caller asks for the next batch


assert list(read_in_batches(list(range(7)), 3)) == [[0, 1, 2], [3, 4, 5], [6]]
squares = (n * n for n in range(10**9))   # generator expression: does NOT build a billion-item list
assert next(squares) == 0 and next(squares) == 1


# ---- 4. asyncio: concurrency for I/O-bound work in ONE thread ----
# FastAPI `async def` endpoints run on this event loop. Rule: never call blocking code
# (time.sleep, requests.get, a sync DB driver) inside `async def`; it freezes everyone.
# (That's why our inventory-service uses plain `def` endpoints: FastAPI runs those in a threadpool.)
async def fetch(name: str, delay: float) -> str:
    await asyncio.sleep(delay)            # non-blocking wait: other tasks run meanwhile
    return name


async def main() -> None:
    start = time.perf_counter()
    results = await asyncio.gather(fetch("price", 0.2), fetch("stock", 0.2), fetch("user", 0.2))
    elapsed = time.perf_counter() - start
    assert results == ["price", "stock", "user"] and elapsed < 0.4, f"ran concurrently in {elapsed:.2f}s"

    try:
        await asyncio.wait_for(fetch("slow", 2), timeout=0.05)   # ALWAYS bound waits
        raise AssertionError("should time out")
    except TimeoutError:
        pass

    async with asyncio.TaskGroup() as tg:                         # structured concurrency (3.11+)
        t1 = tg.create_task(fetch("a", 0.01))
        t2 = tg.create_task(fetch("b", 0.01))
    assert (t1.result(), t2.result()) == ("a", "b")


asyncio.run(main())
print("ALL CHECKS PASSED")
