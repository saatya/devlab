"""Pure unit tests for the pandas logic: no web server, no database. Milliseconds."""

from datetime import UTC, datetime
from decimal import Decimal

import pandas as pd

from app.reports import COLUMNS, summarize_reservations


def frame(rows):
    return pd.DataFrame(rows, columns=COLUMNS)


def test_empty_frame_gives_zero_summary():
    assert summarize_reservations(frame([]))["units"] == 0


def test_released_reservations_are_excluded_and_days_are_bucketed():
    d1 = datetime(2026, 1, 1, 10, tzinfo=UTC)
    d2 = datetime(2026, 1, 3, 9, tzinfo=UTC)
    df = frame([
        (1, "o1", "RESERVED", d1, "A", 2, Decimal("1.10")),
        (2, "o2", "RELEASED", d1, "A", 50, Decimal("1.10")),
        (3, "o3", "RESERVED", d2, "B", 1, Decimal("0.10")),
    ])
    out = summarize_reservations(df)
    assert out["units"] == 3
    assert out["revenue"] == "2.30"  # Decimal math: no 2.3000000000000003
    # resample("D") fills the empty Jan 2 with 0, which is what a chart needs
    assert [x["units"] for x in out["daily_units"]] == [2, 0, 1]
