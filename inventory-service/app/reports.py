"""Analytics with pandas.

WHY pandas here (and not in the request path of reservations)?
- pandas is for *batch analysis* of tabular data: group, aggregate, resample, join.
- It loads data into memory. Fine for a report over thousands of rows;
  for hundreds of millions you would push the aggregation into SQL or a warehouse.
- In pandas 3.x Copy-on-Write is always on and strings get a dedicated `str` dtype.
  Write code that never relies on "did that modify the original?": assign results.
"""

from decimal import Decimal

import pandas as pd
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models import Product, Reservation, ReservationLine

COLUMNS = ["reservation_id", "order_id", "status", "created_at", "sku", "quantity", "unit_price"]


def load_reservation_lines(session: Session) -> pd.DataFrame:
    stmt = (
        select(
            Reservation.id.label("reservation_id"),
            Reservation.order_id,
            Reservation.status,
            Reservation.created_at,
            ReservationLine.sku,
            ReservationLine.quantity,
            ReservationLine.unit_price,
        )
        .join(ReservationLine, ReservationLine.reservation_id == Reservation.id)
    )
    rows = session.execute(stmt).mappings().all()
    return pd.DataFrame(rows, columns=COLUMNS)


def summarize_reservations(df: pd.DataFrame) -> dict:
    """Pure function: DataFrame in, dict out. Easy to test without a database."""
    if df.empty:
        return {"orders": 0, "units": 0, "revenue": "0.00", "by_sku": [], "daily_units": []}

    active = df[df["status"] == "RESERVED"]  # boolean mask filtering
    active = active.assign(  # assign() returns a NEW frame (Copy-on-Write friendly)
        created_at=pd.to_datetime(active["created_at"], utc=True),
        revenue=active["quantity"] * active["unit_price"].map(Decimal),  # keep money exact
    )

    by_sku = (
        active.groupby("sku", as_index=False)
        .agg(units=("quantity", "sum"), orders=("order_id", "nunique"), revenue=("revenue", "sum"))
        .sort_values(["units", "sku"], ascending=[False, True])
    )
    daily = active.set_index("created_at").resample("D")["quantity"].sum()  # time-series bucketing

    total_revenue = sum(active["revenue"], Decimal("0"))
    return {
        "orders": int(active["order_id"].nunique()),
        "units": int(active["quantity"].sum()),
        "revenue": f"{total_revenue:.2f}",
        "by_sku": [
            {"sku": r.sku, "units": int(r.units), "orders": int(r.orders), "revenue": f"{r.revenue:.2f}"}
            for r in by_sku.itertuples(index=False)
        ],
        "daily_units": [{"day": d.date().isoformat(), "units": int(u)} for d, u in daily.items()],
    }


def low_stock(session: Session, threshold: int) -> list[dict]:
    stmt = select(Product.sku, Product.name, Product.stock).where(Product.stock < threshold)
    df = pd.DataFrame(session.execute(stmt).mappings().all(), columns=["sku", "name", "stock"])
    if df.empty:
        return []
    df = df.assign(shortfall=threshold - df["stock"]).sort_values("stock")
    return [{k: (int(v) if k in ("stock", "shortfall") else v) for k, v in row.items()}
            for row in df.to_dict(orient="records")]
