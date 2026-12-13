"""HTTP layer: thin controllers. Parse input, call the service, shape the output.

If a function here grows business `if`s, that logic belongs in services.py.
"""

from typing import Annotated

from fastapi import APIRouter, Depends, Header, Query, Response, status
from sqlalchemy import text
from sqlalchemy.orm import Session

from app import reports
from app.config import Settings, get_settings
from app.db import get_session
from app.schemas import Page, ProductCreate, ProductOut, ReservationOut, ReservationRequest, StockAdjustment
from app.services import InventoryService

SessionDep = Annotated[Session, Depends(get_session)]


def get_service(session: SessionDep) -> InventoryService:
    return InventoryService(session)


ServiceDep = Annotated[InventoryService, Depends(get_service)]

api = APIRouter(prefix="/api/v1")
health = APIRouter(tags=["health"])


@api.post("/products", response_model=ProductOut, status_code=status.HTTP_201_CREATED, tags=["products"])
def create_product(body: ProductCreate, svc: ServiceDep):
    return svc.create_product(body)


@api.get("/products", response_model=Page[ProductOut], tags=["products"])
def list_products(svc: ServiceDep,
                  limit: Annotated[int, Query(ge=1, le=100)] = 20,
                  offset: Annotated[int, Query(ge=0)] = 0):
    items, total = svc.list_products(limit, offset)
    return Page[ProductOut](items=[ProductOut.model_validate(p) for p in items],
                            limit=limit, offset=offset, total=total)


@api.get("/products/{sku}", response_model=ProductOut, tags=["products"])
def get_product(sku: str, svc: ServiceDep):
    return svc.get_product(sku)


@api.patch("/products/{sku}/stock", response_model=ProductOut, tags=["products"])
def adjust_stock(sku: str, body: StockAdjustment, svc: ServiceDep):
    return svc.adjust_stock(sku, body)


@api.post("/reservations", response_model=ReservationOut, tags=["reservations"],
          status_code=status.HTTP_201_CREATED,
          responses={200: {"description": "Replay of an earlier request with the same Idempotency-Key"}})
def reserve(body: ReservationRequest, svc: ServiceDep, response: Response,
            idempotency_key: Annotated[str, Header(min_length=8, max_length=64)]):
    reservation, created = svc.reserve(body, idempotency_key)
    if not created:
        response.status_code = status.HTTP_200_OK
    return reservation


@api.post("/reservations/{reservation_id}/release", response_model=ReservationOut, tags=["reservations"])
def release(reservation_id: int, svc: ServiceDep):
    return svc.release(reservation_id)


@api.get("/reports/reservations", tags=["reports"])
def reservation_report(session: SessionDep):
    return reports.summarize_reservations(reports.load_reservation_lines(session))


@api.get("/reports/low-stock", tags=["reports"])
def low_stock_report(session: SessionDep, settings: Annotated[Settings, Depends(get_settings)],
                     threshold: int | None = None):
    return reports.low_stock(session, threshold if threshold is not None else settings.low_stock_threshold)


# Kubernetes probes. LIVENESS: "is the process stuck?" (never check the DB here,
# or a DB outage restarts every pod). READINESS: "can I take traffic right now?"
@health.get("/livez")
def livez():
    return {"status": "ok"}


@health.get("/readyz")
def readyz(session: SessionDep, response: Response):
    try:
        session.execute(text("SELECT 1"))
        return {"status": "ready"}
    except Exception:
        response.status_code = status.HTTP_503_SERVICE_UNAVAILABLE
        return {"status": "db unavailable"}
