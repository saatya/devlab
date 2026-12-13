"""ORM models = Python classes mapped to database tables (SQLAlchemy 2.0 typed style).

Design notes you should be able to explain in an interview:
- `sku` is UNIQUE: the database, not just Python code, protects against duplicates.
- CHECK (stock >= 0): even a buggy code path cannot oversell; the DB refuses it.
- `idempotency_key` is UNIQUE: if a client retries the same request (network blip),
  we return the first result instead of reserving stock twice.
- Money uses Numeric(12, 2) -> Python Decimal. Never store money as float.
"""

from datetime import datetime
from decimal import Decimal

from sqlalchemy import CheckConstraint, DateTime, ForeignKey, Integer, Numeric, String, func
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.db import Base


class Product(Base):
    __tablename__ = "products"
    __table_args__ = (CheckConstraint("stock >= 0", name="ck_products_stock_non_negative"),)

    id: Mapped[int] = mapped_column(primary_key=True)
    sku: Mapped[str] = mapped_column(String(32), unique=True, index=True)
    name: Mapped[str] = mapped_column(String(200))
    unit_price: Mapped[Decimal] = mapped_column(Numeric(12, 2))
    stock: Mapped[int] = mapped_column(Integer)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())


class Reservation(Base):
    __tablename__ = "reservations"

    id: Mapped[int] = mapped_column(primary_key=True)
    idempotency_key: Mapped[str] = mapped_column(String(64), unique=True)
    order_id: Mapped[str] = mapped_column(String(64), index=True)
    status: Mapped[str] = mapped_column(String(16), default="RESERVED")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), server_default=func.now())

    # One reservation has many lines. cascade="all, delete-orphan": lines live and die with it.
    lines: Mapped[list["ReservationLine"]] = relationship(
        back_populates="reservation", cascade="all, delete-orphan", lazy="selectin"
    )


class ReservationLine(Base):
    __tablename__ = "reservation_lines"
    __table_args__ = (CheckConstraint("quantity > 0", name="ck_lines_quantity_positive"),)

    id: Mapped[int] = mapped_column(primary_key=True)
    reservation_id: Mapped[int] = mapped_column(ForeignKey("reservations.id", ondelete="CASCADE"), index=True)
    sku: Mapped[str] = mapped_column(String(32))
    quantity: Mapped[int] = mapped_column(Integer)
    # Snapshot of the price at reservation time: prices change, history must not.
    unit_price: Mapped[Decimal] = mapped_column(Numeric(12, 2))

    reservation: Mapped[Reservation] = relationship(back_populates="lines")
