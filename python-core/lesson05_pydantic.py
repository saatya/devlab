"""Run: python lesson05_pydantic.py      (needs: pip install pydantic pydantic-settings)
Pydantic v2: validate and convert untrusted data (JSON, env vars, files) into typed Python objects.
FastAPI uses it for every request body and response. Learn it once, use it everywhere.
"""

import os
from datetime import datetime
from decimal import Decimal
from enum import Enum
from typing import Annotated, Literal

from pydantic import (BaseModel, ConfigDict, Field, SecretStr, TypeAdapter, ValidationError, computed_field,
                      field_validator, model_validator)
from pydantic_settings import BaseSettings, SettingsConfigDict


class Env(str, Enum):
    DEV = "dev"
    PROD = "prod"


Port = Annotated[int, Field(ge=1, le=65535)]          # reusable constrained type


class Upstream(BaseModel):
    host: str = Field(min_length=1)
    port: Port = 443
    tls: bool = True


class ApiRoute(BaseModel):
    """An API gateway route definition, as a platform team would validate it from YAML."""

    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True, frozen=True)

    name: str = Field(pattern=r"^[a-z][a-z0-9-]{2,40}$")
    path: str
    methods: list[Literal["GET", "POST", "PUT", "PATCH", "DELETE"]] = ["GET"]
    upstream: Upstream                                  # nested model
    rate_limit_per_min: int | None = Field(default=None, gt=0)
    env: Env = Env.DEV
    created: datetime | None = None

    @field_validator("path")
    @classmethod
    def path_must_be_absolute(cls, v: str) -> str:
        if not v.startswith("/"):
            raise ValueError("path must start with /")
        return v.rstrip("/") or "/"

    @model_validator(mode="after")
    def prod_needs_tls_and_limits(self) -> "ApiRoute":
        if self.env is Env.PROD and (not self.upstream.tls or self.rate_limit_per_min is None):
            raise ValueError("prod routes require TLS and a rate limit")
        return self

    @computed_field
    @property
    def url(self) -> str:
        scheme = "https" if self.upstream.tls else "http"
        return f"{scheme}://{self.upstream.host}:{self.upstream.port}{self.path}"


# ---- 1. Parse + coerce: strings from JSON/YAML become proper types ----
raw = {"name": "payments-v1", "path": "/payments/", "methods": ["GET", "POST"],
       "upstream": {"host": "pay.svc", "port": "8443"}, "created": "2026-12-01T10:00:00Z"}
route = ApiRoute.model_validate(raw)
assert route.upstream.port == 8443 and isinstance(route.created, datetime), "'8443' -> 8443, ISO str -> datetime"
assert route.path == "/payments" and route.url == "https://pay.svc:8443/payments"

# ---- 2. Errors are structured: perfect for API error responses ----
try:
    ApiRoute.model_validate({"name": "X", "path": "pay", "methods": ["FETCH"], "upstream": {"host": ""}, "oops": 1})
    raise AssertionError("should fail")
except ValidationError as e:
    fields = {err["loc"][0] for err in e.errors()}
    assert fields == {"name", "path", "methods", "upstream", "oops"}, fields

try:
    ApiRoute.model_validate({**raw, "env": "prod"})
    raise AssertionError("prod without rate limit should fail")
except ValidationError as e:
    assert "rate limit" in str(e)

# ---- 3. Serialize ----
as_json = route.model_dump_json(exclude_none=True)
assert '"url":"https://pay.svc:8443/payments"' in as_json, "computed fields are included"
assert route.model_dump(include={"name"}) == {"name": "payments-v1"}

# ---- 4. Immutability + copies ----
try:
    route.name = "changed"  # type: ignore[misc]
    raise AssertionError("frozen")
except ValidationError:
    pass
v2 = route.model_copy(update={"name": "payments-v2"})
assert v2.name == "payments-v2" and route.name == "payments-v1"

# ---- 5. TypeAdapter: validate things that are not models (lists, dicts, unions) ----
routes = TypeAdapter(list[ApiRoute]).validate_python([raw, {**raw, "name": "payments-v2"}])
assert len(routes) == 2


# ---- 6. Settings from environment variables, with secrets that don't leak in logs ----
class GatewaySettings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="GW_")
    env: Env = Env.DEV
    admin_token: SecretStr                         # value hidden in repr/logs
    max_body_kb: int = Field(default=1024, gt=0)


os.environ.update({"GW_ENV": "prod", "GW_ADMIN_TOKEN": "s3cr3t-from-k8s-secret", "GW_MAX_BODY_KB": "512"})
s = GatewaySettings()
assert s.env is Env.PROD and s.max_body_kb == 512
assert "s3cr3t" not in repr(s) and s.admin_token.get_secret_value().startswith("s3cr3t"), "SecretStr masks"

# ---- 7. Decimal precision for money ----
class Price(BaseModel):
    amount: Decimal = Field(max_digits=12, decimal_places=2)


assert Price(amount="19.99").amount == Decimal("19.99")
try:
    Price(amount="1.999")
    raise AssertionError("too many decimals")
except ValidationError:
    pass

print("ALL CHECKS PASSED")
