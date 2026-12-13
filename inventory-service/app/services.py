"""Business logic (the "service layer").

Rules this layer follows:
1. No HTTP here. It takes plain data, returns domain objects, raises domain errors.
   That makes it easy to unit-test and reuse (CLI, batch job, message consumer).
2. It owns the transaction boundary: one public method = one commit (or rollback).
3. Concurrency is handled by the DATABASE (row locks, unique constraints),
   because you will run 2+ replicas in Kubernetes. A Python lock only protects
   one process; it is useless across pods.
"""

import logging

from sqlalchemy import func, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.errors import Conflict, InsufficientStock, NotFound
from app.models import Product, Reservation, ReservationLine
from app.observability import RESERVATIONS
from app.schemas import ProductCreate, ReservationRequest, StockAdjustment

log = logging.getLogger(__name__)


class InventoryService:
    def __init__(self, session: Session) -> None:
        self.session = session  # dependency injection: the caller decides which session

    # ---------- products ----------
    def create_product(self, data: ProductCreate) -> Product:
        product = Product(**data.model_dump())
        self.session.add(product)
        try:
            self.session.commit()
        except IntegrityError:
            # We rely on the UNIQUE constraint instead of "check then insert",
            # because check-then-insert has a race between two pods.
            self.session.rollback()
            raise Conflict(f"product {data.sku} already exists", sku=data.sku) from None
        log.info("product created", extra={"sku": product.sku})
        return product

    def get_product(self, sku: str) -> Product:
        product = self.session.scalar(select(Product).where(Product.sku == sku.upper()))
        if product is None:
            raise NotFound(f"product {sku} not found", sku=sku)
        return product

    def list_products(self, limit: int, offset: int) -> tuple[list[Product], int]:
        total = self.session.scalar(select(func.count()).select_from(Product)) or 0
        # ALWAYS order when paginating; without ORDER BY the DB may return rows in any order.
        rows = self.session.scalars(select(Product).order_by(Product.sku).limit(limit).offset(offset))
        return list(rows), total

    def adjust_stock(self, sku: str, adj: StockAdjustment) -> Product:
        product = self.session.scalar(
            select(Product).where(Product.sku == sku.upper()).with_for_update()  # row lock
        )
        if product is None:
            raise NotFound(f"product {sku} not found", sku=sku)
        if product.stock + adj.delta < 0:
            raise InsufficientStock(f"cannot remove {-adj.delta}; only {product.stock} left", sku=sku)
        product.stock += adj.delta
        self.session.commit()
        log.info("stock adjusted", extra={"sku": sku, "delta": adj.delta, "reason": adj.reason})
        return product

    # ---------- reservations ----------
    def reserve(self, req: ReservationRequest, idempotency_key: str) -> tuple[Reservation, bool]:
        """Reserve all items or none (atomic). Returns (reservation, created?)."""
        existing = self._find_by_key(idempotency_key)
        if existing is not None:
            return self._replay(existing, req), False

        # Lock rows in a FIXED order (sorted by sku). If two requests lock A then B
        # and B then A they can deadlock; a global order prevents that.
        wanted = {item.sku: item.quantity for item in req.items}
        products = self.session.scalars(
            select(Product).where(Product.sku.in_(sorted(wanted))).order_by(Product.sku).with_for_update()
        ).all()
        found = {p.sku: p for p in products}

        missing = sorted(set(wanted) - set(found))
        if missing:
            self.session.rollback()
            RESERVATIONS.labels(result="not_found").inc()
            raise NotFound("unknown sku(s)", skus=missing)

        short = [
            {"sku": sku, "requested": qty, "available": found[sku].stock}
            for sku, qty in wanted.items()
            if found[sku].stock < qty
        ]
        if short:
            self.session.rollback()
            RESERVATIONS.labels(result="insufficient").inc()
            raise InsufficientStock("not enough stock for some items", shortages=short)

        reservation = Reservation(idempotency_key=idempotency_key, order_id=req.order_id)
        for sku, qty in wanted.items():
            found[sku].stock -= qty
            reservation.lines.append(ReservationLine(sku=sku, quantity=qty, unit_price=found[sku].unit_price))
        self.session.add(reservation)
        try:
            self.session.commit()
        except IntegrityError:
            # Two identical retries raced; the other one won. Return its result.
            self.session.rollback()
            winner = self._find_by_key(idempotency_key)
            if winner is None:
                raise
            return self._replay(winner, req), False

        RESERVATIONS.labels(result="reserved").inc()
        log.info("reserved", extra={"order_id": req.order_id, "reservation_id": reservation.id})
        return reservation, True

    def release(self, reservation_id: int) -> Reservation:
        """Give stock back. Idempotent: releasing twice is a no-op, not an error."""
        reservation = self.session.get(Reservation, reservation_id, with_for_update=True)
        if reservation is None:
            raise NotFound(f"reservation {reservation_id} not found")
        if reservation.status == "RELEASED":
            return reservation
        skus = sorted(line.sku for line in reservation.lines)
        stmt = select(Product).where(Product.sku.in_(skus)).order_by(Product.sku).with_for_update()
        products = {p.sku: p for p in self.session.scalars(stmt)}
        for line in reservation.lines:
            products[line.sku].stock += line.quantity
        reservation.status = "RELEASED"
        self.session.commit()
        RESERVATIONS.labels(result="released").inc()
        return reservation

    # ---------- helpers ----------
    def _find_by_key(self, key: str) -> Reservation | None:
        return self.session.scalar(select(Reservation).where(Reservation.idempotency_key == key))

    @staticmethod
    def _replay(existing: Reservation, req: ReservationRequest) -> Reservation:
        # Same key but a DIFFERENT order = client bug. Refuse loudly instead of guessing.
        if existing.order_id != req.order_id:
            raise Conflict("idempotency key already used for a different order")
        RESERVATIONS.labels(result="replayed").inc()
        return existing
