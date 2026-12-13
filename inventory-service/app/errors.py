"""Domain errors and one place that turns them into HTTP responses.

Pattern: the service layer raises *business* exceptions (it knows nothing about HTTP).
The web layer maps them to status codes using RFC 9457 "problem details" JSON,
the same format Spring Boot's ProblemDetail uses. Both services speak one error language.
"""

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse


class DomainError(Exception):
    status = 400
    title = "Bad request"

    def __init__(self, detail: str, **extra: object) -> None:
        super().__init__(detail)
        self.detail = detail
        self.extra = extra


class NotFound(DomainError):
    status, title = 404, "Not found"


class Conflict(DomainError):
    status, title = 409, "Conflict"


class InsufficientStock(DomainError):
    status, title = 409, "Insufficient stock"


def register_error_handlers(app: FastAPI) -> None:
    @app.exception_handler(DomainError)
    async def handle_domain_error(request: Request, exc: DomainError) -> JSONResponse:
        body = {
            "type": "about:blank",
            "title": exc.title,
            "status": exc.status,
            "detail": exc.detail,
            "instance": request.url.path,
            **exc.extra,
        }
        return JSONResponse(body, status_code=exc.status, media_type="application/problem+json")
