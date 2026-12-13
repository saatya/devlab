"""Pydantic models = the API contract (what JSON comes in and goes out).

WHY separate schemas from ORM models?
- The API contract must not change just because a DB column was renamed.
- Input models validate untrusted data; output models control what we expose
  (we never leak internal columns by accident).
"""

from datetime import datetime
from decimal import Decimal
from typing import Annotated

from pydantic import BaseModel, ConfigDict, Field, computed_field, field_validator, model_validator

# Annotated types = reusable validation rules. Define once, use everywhere.
Sku = Annotated[str, Field(min_length=3, max_length=32, pattern=r"^[A-Z0-9-]+$")]
PositiveQty = Annotated[int, Field(gt=0, le=1000)]


class ProductCreate(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")  # reject unknown fields

    sku: Sku
    name: str = Field(min_length=1, max_length=200)
    unit_price: Decimal = Field(gt=0, max_digits=12, decimal_places=2)
    stock: int = Field(ge=0)

    @field_validator("sku", mode="before")
    @classmethod
    def upper_sku(cls, v: object) -> object:
        # Normalize BEFORE the pattern check runs: "abc-1" becomes "ABC-1".
        return v.upper() if isinstance(v, str) else v


class ProductOut(BaseModel):
    # from_attributes=True lets Pydantic read an ORM object (product.sku, ...).
    model_config = ConfigDict(from_attributes=True)

    sku: str
    name: str
    unit_price: Decimal
    stock: int
    created_at: datetime | None = None


class StockAdjustment(BaseModel):
    delta: int = Field(description="Positive to add stock, negative to remove")
    reason: str = Field(min_length=3, max_length=100)

    @field_validator("delta")
    @classmethod
    def non_zero(cls, v: int) -> int:
        if v == 0:
            raise ValueError("delta must not be zero")
        return v


class ReservationItem(BaseModel):
    sku: Sku
    quantity: PositiveQty


class ReservationRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    order_id: str = Field(min_length=1, max_length=64)
    items: list[ReservationItem] = Field(min_length=1, max_length=50)

    @model_validator(mode="after")
    def no_duplicate_skus(self) -> "ReservationRequest":
        # Cross-field rule: needs the whole object, so it is a model_validator.
        skus = [i.sku for i in self.items]
        if len(skus) != len(set(skus)):
            raise ValueError("each sku may appear only once; merge the quantities")
        return self


class ReservationLineOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)
    sku: str
    quantity: int
    unit_price: Decimal


class ReservationOut(BaseModel):
    model_config = ConfigDict(from_attributes=True)
    id: int
    order_id: str
    status: str
    lines: list[ReservationLineOut]

    # computed_field: derived value that IS included in the JSON output.
    @computed_field
    @property
    def total(self) -> Decimal:
        return sum((line.unit_price * line.quantity for line in self.lines), Decimal("0"))


class Page[T](BaseModel):
    """Generic page wrapper (Python 3.12+ generic syntax). Same idea as Spring's Page<T>."""

    items: list[T]
    limit: int
    offset: int
    total: int
