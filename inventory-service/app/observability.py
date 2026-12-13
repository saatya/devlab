"""Logs + metrics. (Traces come from the OpenTelemetry Operator, see k8s/observability.)

The three pillars:
- LOGS: what happened, one JSON object per line so Loki/Splunk/ELK can parse fields.
- METRICS: numbers over time (rate, errors, duration = the "RED" method). Prometheus scrapes /metrics.
- TRACES: one request's path across services. Correlate with logs via request id / trace id.
"""

import json
import logging
import time
import uuid
from contextvars import ContextVar

from prometheus_client import Counter, Histogram
from starlette.middleware.base import BaseHTTPMiddleware
from starlette.requests import Request
from starlette.responses import Response

# ContextVar = "a global that is private to the current request" (safe with async).
request_id_var: ContextVar[str] = ContextVar("request_id", default="-")

HTTP_DURATION = Histogram(
    "http_server_request_duration_seconds",
    "HTTP request duration",
    ["method", "route", "status"],  # route TEMPLATE, never the raw path (cardinality!)
)
RESERVATIONS = Counter("inventory_reservations_total", "Reservation outcomes", ["result"])

_STANDARD_ATTRS = set(vars(logging.makeLogRecord({})))


class JsonFormatter(logging.Formatter):
    def format(self, record: logging.LogRecord) -> str:
        payload = {
            "ts": self.formatTime(record, "%Y-%m-%dT%H:%M:%S%z"),
            "level": record.levelname,
            "logger": record.name,
            "msg": record.getMessage(),
            "request_id": request_id_var.get(),
        }
        # Anything passed via logger.info(..., extra={...}) becomes a JSON field.
        payload.update({k: v for k, v in vars(record).items() if k not in _STANDARD_ATTRS})
        if record.exc_info:
            payload["exc"] = self.formatException(record.exc_info)
        return json.dumps(payload, default=str)


def configure_logging(level: str) -> None:
    handler = logging.StreamHandler()  # stdout: in containers, the platform collects it
    handler.setFormatter(JsonFormatter())
    root = logging.getLogger()
    root.handlers[:] = [handler]
    root.setLevel(level)


class RequestContextMiddleware(BaseHTTPMiddleware):
    """Assigns a request id, times the request, logs one line, records metrics."""

    async def dispatch(self, request: Request, call_next) -> Response:
        rid = request.headers.get("x-request-id") or str(uuid.uuid4())
        token = request_id_var.set(rid)
        start = time.perf_counter()
        status = 500
        try:
            response = await call_next(request)
            status = response.status_code
            response.headers["x-request-id"] = rid  # echo back so callers can correlate
            return response
        finally:
            elapsed = time.perf_counter() - start
            route = request.scope.get("route")
            template = getattr(route, "path", "unmatched")
            if template not in ("/metrics", "/livez", "/readyz"):
                HTTP_DURATION.labels(request.method, template, str(status)).observe(elapsed)
                logging.getLogger("access").info(
                    "request", extra={"method": request.method, "route": template,
                                      "status": status, "duration_ms": round(elapsed * 1000, 1)}
                )
            request_id_var.reset(token)
