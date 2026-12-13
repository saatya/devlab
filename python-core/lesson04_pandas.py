"""Run: python lesson04_pandas.py      (needs: pip install pandas)
pandas drills on a realistic dataset: API gateway access logs.
You will do this exact kind of analysis for SLO reports, capacity planning, incident reviews.

pandas 3.x notes (released Jan 2026):
- Copy-on-Write is ALWAYS on: a filtered frame never secretly modifies the original.
  Assign results back (df = df.assign(...)) instead of chained in-place edits.
- String columns get the dedicated `str` dtype instead of `object`.
"""

import io

import numpy as np
import pandas as pd

CSV = """ts,api,status,latency_ms,consumer
2026-12-01T10:00:01Z,payments,200,120,mobile
2026-12-01T10:00:02Z,payments,500,900,web
2026-12-01T10:00:03Z,accounts,200,45,mobile
2026-12-01T10:01:10Z,payments,200,130,partner
2026-12-01T10:01:30Z,accounts,404,30,web
2026-12-01T10:02:05Z,payments,200,,mobile
2026-12-01T10:02:40Z,cards,503,1500,partner
2026-12-01T10:03:00Z,cards,200,200,web
"""

# ---- 1. Load + inspect ----
df = pd.read_csv(io.StringIO(CSV), parse_dates=["ts"])
assert df.shape == (8, 5), "rows x columns"
assert str(df["ts"].dtype).startswith("datetime64"), "parse_dates gave real timestamps"
assert df["latency_ms"].isna().sum() == 1, "one missing latency (NaN)"

# ---- 2. Clean: decide explicitly what missing data means ----
median = df["latency_ms"].median()
df = df.assign(latency_ms=df["latency_ms"].fillna(median))   # assign returns a NEW frame
assert df["latency_ms"].isna().sum() == 0

# ---- 3. Derive columns (vectorized: no Python loops) ----
df = df.assign(
    is_error=df["status"] >= 500,
    status_class=(df["status"] // 100).astype(str) + "xx",
    minute=df["ts"].dt.floor("min"),
)
assert df["is_error"].sum() == 2

# ---- 4. Filter with boolean masks; .loc for label-based selection ----
slow_payments = df.loc[(df["api"] == "payments") & (df["latency_ms"] > 200), ["ts", "latency_ms"]]
assert len(slow_payments) == 1
assert df.query("api == 'cards' and status == 200").shape[0] == 1, "query() is a readable alternative"

# ---- 5. groupby + agg: the heart of reporting ----
per_api = (
    df.groupby("api")
    .agg(requests=("status", "size"),
         errors=("is_error", "sum"),
         p50=("latency_ms", "median"),
         p95=("latency_ms", lambda s: s.quantile(0.95)))
    .assign(error_rate=lambda t: (t["errors"] / t["requests"]).round(3))
    .sort_values("requests", ascending=False)
)
assert per_api.loc["payments", "requests"] == 4
assert per_api.loc["cards", "error_rate"] == 0.5

# SLO check: availability per API vs a 99.9% target
slo = per_api.assign(availability=1 - per_api["error_rate"], meets_slo=lambda t: t["availability"] >= 0.999)
assert slo["meets_slo"].tolist() == [False, True, False]

# ---- 6. Pivot: requests per API per status class (like an Excel pivot table) ----
pivot = df.pivot_table(index="api", columns="status_class", values="status", aggfunc="count", fill_value=0)
assert pivot.loc["accounts", "4xx"] == 1

# ---- 7. Time series: resample into 1-minute buckets ----
per_minute = df.set_index("ts").resample("1min")["status"].count()
assert per_minute.tolist() == [3, 2, 2, 1]

# ---- 8. merge (SQL JOIN) with a reference table ----
owners = pd.DataFrame({"api": ["payments", "accounts"], "team": ["pay-team", "acct-team"]})
joined = df.merge(owners, on="api", how="left")          # left join keeps 'cards' with NaN team
assert joined["team"].isna().sum() == 2
assert joined.merge(owners, on="api", how="inner").shape[0] == 6

# ---- 9. apply vs vectorized: prefer vectorized (much faster on big data) ----
df = df.assign(tier=np.select([df["latency_ms"] < 100, df["latency_ms"] < 500], ["fast", "ok"], default="slow"))
assert df["tier"].value_counts().to_dict() == {"ok": 4, "fast": 2, "slow": 2}

# ---- 10. Export ----
out = per_api.reset_index().to_dict(orient="records")
assert out[0]["api"] == "payments"
csv_text = per_api.to_csv()
assert csv_text.startswith("api,requests")

print(per_api.to_string())
print("ALL CHECKS PASSED")
