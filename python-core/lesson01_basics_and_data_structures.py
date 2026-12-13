"""Run: python lesson01_basics_and_data_structures.py
Python core in one file. Every `assert` is a check; silence + "ALL CHECKS PASSED" = good.
Exercise: break one assert on purpose, read the error, fix it.
"""

from collections import Counter, defaultdict, deque
from decimal import Decimal

# ---- 1. Dynamic typing, but strong typing ----
x = 10
x = "ten"            # a name can point to anything ...
try:
    "1" + 1          # ... but Python never silently converts types
except TypeError:
    pass
assert int("1") + 1 == 2, "convert explicitly"

# ---- 2. Numbers ----
assert 7 // 2 == 3 and 7 % 2 == 1 and 7 / 2 == 3.5, "// floor division, % remainder, / true division"
assert 0.1 + 0.2 != 0.3, "floats are binary approximations"
assert Decimal("0.1") + Decimal("0.2") == Decimal("0.3"), "Decimal for money"
assert 2**100 > 10**30, "ints never overflow in Python (unlike Java int)"

# ---- 3. Strings ----
name = "  Satya  "
assert name.strip().lower() == "satya"
assert f"{3.14159:.2f}" == "3.14", "f-strings format inline"
assert "a,b,c".split(",") == ["a", "b", "c"] and "-".join(["a", "b"]) == "a-b"
assert "hello"[1:4] == "ell" and "hello"[::-1] == "olleh", "slicing [start:stop:step]"

# ---- 4. Truthiness: empty things are False ----
assert not [] and not {} and not "" and not 0 and not None
assert [0] and " ", "non-empty containers are True even if they contain falsy things"

# ---- 5. list: ordered, mutable ----
nums = [5, 3, 8]
nums.append(1)
assert sorted(nums) == [1, 3, 5, 8] and nums == [5, 3, 8, 1], "sorted() returns NEW list; .sort() changes in place"
squares = [n * n for n in range(5) if n % 2 == 0]   # list comprehension
assert squares == [0, 4, 16]

# Aliasing trap: two names, ONE list
a = [1, 2]
b = a
b.append(3)
assert a == [1, 2, 3], "assignment does not copy"
c = a.copy()
c.append(4)
assert a == [1, 2, 3], ".copy() (or list(a)) makes a new list"

# ---- 6. tuple: immutable, use for fixed records and dict keys ----
point = (3, 4)
px, py = point                    # unpacking
assert (px, py) == (3, 4)
first, *rest = [1, 2, 3]
assert rest == [2, 3], "star-unpacking"

# ---- 7. dict: key -> value, insertion ordered (3.7+) ----
prices = {"apple": Decimal("1.50"), "banana": Decimal("0.25")}
prices["cherry"] = Decimal("9.99")
assert prices.get("durian") is None and prices.get("durian", 0) == 0
assert list(prices) == ["apple", "banana", "cherry"], "dicts keep insertion order"
inverted = {v: k for k, v in prices.items()}       # dict comprehension
assert inverted[Decimal("0.25")] == "banana"
merged = prices | {"apple": Decimal("2.00")}       # merge (3.9+), right side wins
assert merged["apple"] == Decimal("2.00")

# ---- 8. set: unique values, fast membership ----
seen = {"a", "b"}
assert "a" in seen and ({"a", "b"} & {"b", "c"}) == {"b"} and ({"a"} | {"b"}) == {"a", "b"}

# ---- 9. collections: batteries included ----
words = "to be or not to be".split()
assert Counter(words).most_common(1) == [("to", 2)], "Counter counts"
groups = defaultdict(list)                          # no KeyError on first access
for team, person in [("api", "satya"), ("sre", "ravi"), ("api", "sonia")]:
    groups[team].append(person)
assert groups["api"] == ["satya", "sonia"]
q = deque(maxlen=3)                                 # fast both ends; maxlen = rolling window
for i in range(5):
    q.append(i)
assert list(q) == [2, 3, 4]

# ---- 10. Control flow, enumerate, zip, match ----
total = 0
for i, v in enumerate([10, 20, 30], start=1):
    total += i * v
assert total == 140
assert dict(zip(["a", "b"], [1, 2])) == {"a": 1, "b": 2}


def http_kind(status: int) -> str:
    match status:                                   # structural pattern matching (3.10+)
        case 200 | 201 | 204:
            return "success"
        case 404:
            return "not found"
        case s if 500 <= s < 600:
            return "server error"
        case _:
            return "other"


assert http_kind(201) == "success" and http_kind(503) == "server error"

# ---- 11. is vs == ----
assert [1] == [1] and [1] is not [1], "== compares value; `is` compares identity. Use `is` only for None"

print("ALL CHECKS PASSED")
