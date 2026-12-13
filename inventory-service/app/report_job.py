"""Batch entrypoint for the nightly Kubernetes CronJob.

Same codebase and image as the API, different command:
    python -m app.report_job
A CronJob pod starts, runs this, prints one JSON line (collected by the log pipeline), exits 0.
Exit code != 0 marks the Job as failed, so it can be retried and alerted on.
"""

import logging
import sys

from app.config import get_settings
from app.db import build_engine, build_session_factory
from app.observability import configure_logging
from app.reports import load_reservation_lines, low_stock, summarize_reservations


def main() -> int:
    settings = get_settings()
    configure_logging(settings.log_level)
    engine = build_engine(settings.database_url)
    try:
        with build_session_factory(engine)() as session:
            report = {
                "reservations": summarize_reservations(load_reservation_lines(session)),
                "low_stock": low_stock(session, settings.low_stock_threshold),
            }
        logging.getLogger("report").info("nightly report", extra={"report": report})
        return 0
    except Exception:
        logging.getLogger("report").exception("report failed")
        return 1
    finally:
        engine.dispose()


if __name__ == "__main__":
    sys.exit(main())
