"""Run: python lesson02_functions_classes.py
Functions (args, closures, decorators) and classes (dataclass, Protocol, ABC, properties, dunders).
"""

import functools
import time
from abc import ABC, abstractmethod
from dataclasses import dataclass, field
from decimal import Decimal
from enum import Enum
from typing import Protocol


# ---- 1. Arguments ----
def connect(host: str, port: int = 5432, *, timeout: float = 3.0, **options) -> str:
    """`*` makes timeout keyword-only: connect("db", timeout=1). **options collects extras."""
    return f"{host}:{port} t={timeout} {sorted(options)}"


assert connect("db", timeout=1, ssl=True) == "db:5432 t=1 ['ssl']"


def total(*amounts: Decimal) -> Decimal:
    return sum(amounts, Decimal("0"))


assert total(Decimal("1.1"), Decimal("2.2")) == Decimal("3.3")


# Mutable default trap: the default list is created ONCE and shared across calls.
def bad_append(item, bucket=[]):  # noqa: B006 (intentional bug for teaching)
    bucket.append(item)
    return bucket


bad_append(1)
assert bad_append(2) == [1, 2], "surprise! shared default"


def good_append(item, bucket: list | None = None) -> list:
    bucket = [] if bucket is None else bucket
    bucket.append(item)
    return bucket


good_append(1)
assert good_append(2) == [2]


# ---- 2. Functions are values; closures remember their environment ----
def make_multiplier(n: int):
    def multiply(x: int) -> int:
        return x * n          # `n` is captured from the enclosing scope
    return multiply


triple = make_multiplier(3)
assert triple(5) == 15
assert sorted(["bb", "a", "ccc"], key=len) == ["a", "bb", "ccc"], "pass functions as arguments"
assert list(map(lambda s: s.upper(), ["a"])) == ["A"]


# ---- 3. Decorators: wrap a function to add behaviour (logging, timing, retry, auth) ----
# FastAPI's @app.get and pytest's @pytest.fixture are decorators.
def retry(times: int, exceptions: tuple[type[Exception], ...] = (Exception,)):
    def decorator(func):
        @functools.wraps(func)          # keep the original name/docstring
        def wrapper(*args, **kwargs):
            for attempt in range(1, times + 1):
                try:
                    return func(*args, **kwargs)
                except exceptions:
                    if attempt == times:
                        raise
                    time.sleep(0.01 * attempt)
        return wrapper
    return decorator


calls = {"n": 0}


@retry(times=3, exceptions=(ConnectionError,))
def flaky() -> str:
    calls["n"] += 1
    if calls["n"] < 3:
        raise ConnectionError("blip")
    return "ok"


assert flaky() == "ok" and calls["n"] == 3 and flaky.__name__ == "flaky"


@functools.lru_cache(maxsize=128)       # memoization decorator from the standard library
def fib(n: int) -> int:
    return n if n < 2 else fib(n - 1) + fib(n - 2)


assert fib(80) == 23416728348467685, "instant thanks to caching"


# ---- 4. Classes ----
class Account:
    interest_rate = Decimal("0.02")             # class attribute: shared by all instances

    def __init__(self, owner: str, balance: Decimal = Decimal("0")) -> None:
        self.owner = owner                       # instance attributes
        self._balance = balance                  # leading underscore = "internal, please don't touch"

    @property
    def balance(self) -> Decimal:                # read-only attribute computed by a method
        return self._balance

    def deposit(self, amount: Decimal) -> None:
        if amount <= 0:
            raise ValueError("deposit must be positive")
        self._balance += amount

    def __repr__(self) -> str:                   # what you see in logs/debugger
        return f"Account({self.owner!r}, {self._balance})"

    def __eq__(self, other: object) -> bool:
        return isinstance(other, Account) and (self.owner, self._balance) == (other.owner, other._balance)

    __hash__ = None  # mutable object with custom __eq__: explicitly unhashable


acct = Account("satya")
acct.deposit(Decimal("10"))
assert acct.balance == Decimal("10") and repr(acct) == "Account('satya', 10)"
try:
    acct.balance = Decimal("1000000")            # type: ignore[misc]
    raise AssertionError("should not be settable")
except AttributeError:
    pass


# ---- 5. dataclass: like a Java record. frozen=True makes it immutable + hashable ----
@dataclass(frozen=True, slots=True)
class Money:
    amount: Decimal
    currency: str = "USD"

    def __post_init__(self) -> None:             # validation hook
        if len(self.currency) != 3:
            raise ValueError("ISO 4217 code expected")

    def __add__(self, other: "Money") -> "Money":    # operator overloading: m1 + m2
        if other.currency != self.currency:
            raise ValueError("currency mismatch")
        return Money(self.amount + other.amount, self.currency)


assert Money(Decimal("1.5")) + Money(Decimal("2")) == Money(Decimal("3.5"))
assert len({Money(Decimal("1")), Money(Decimal("1"))}) == 1, "frozen dataclasses are hashable"


@dataclass
class Cart:
    items: list[str] = field(default_factory=list)   # the RIGHT way to default a mutable field


assert Cart().items is not Cart().items


# ---- 6. Inheritance with ABC: force subclasses to implement a method ----
class Notifier(ABC):
    @abstractmethod
    def send(self, to: str, msg: str) -> str: ...

    def broadcast(self, people: list[str], msg: str) -> list[str]:
        return [self.send(p, msg) for p in people]


class Email(Notifier):
    def send(self, to: str, msg: str) -> str:
        return f"email {to}"


assert Email().broadcast(["a", "b"], "hi") == ["email a", "email b"]
try:
    Notifier()  # type: ignore[abstract]
    raise AssertionError("abstract class must not instantiate")
except TypeError:
    pass


# ---- 7. Protocol: "duck typing" checked by type checkers. No inheritance needed ----
class PriceSource(Protocol):
    def price(self, sku: str) -> Decimal: ...


class FixedPrices:                    # never mentions PriceSource, still satisfies it
    def price(self, sku: str) -> Decimal:
        return Decimal("9.99")


def checkout(source: PriceSource, skus: list[str]) -> Decimal:
    return sum((source.price(s) for s in skus), Decimal("0"))


assert checkout(FixedPrices(), ["a", "b"]) == Decimal("19.98")


# ---- 8. Enum ----
class Status(str, Enum):              # str mix-in: serializes nicely to JSON
    RESERVED = "RESERVED"
    RELEASED = "RELEASED"


assert Status("RESERVED") is Status.RESERVED and Status.RELEASED == "RELEASED"

print("ALL CHECKS PASSED")
