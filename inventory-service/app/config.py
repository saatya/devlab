"""Application settings.

WHY pydantic-settings?
- Config comes from environment variables (12-factor app). In Kubernetes those
  env vars are filled from ConfigMaps and from Secrets that an operator
  generates, so no password ever lives in code or in git.
- Values are validated and typed at startup. A bad value fails fast at boot,
  not at 2 a.m. on the first request that touches it.
"""

from functools import lru_cache

from pydantic import Field, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    # Every field maps to an env var with this prefix, e.g. INVENTORY_DATABASE_URL.
    model_config = SettingsConfigDict(env_prefix="INVENTORY_", env_file=".env", extra="ignore")

    app_name: str = "inventory-service"
    # Default is a local SQLite file so a beginner can run the app with zero setup.
    database_url: str = "sqlite:///./inventory.db"
    log_level: str = Field(default="INFO", pattern="^(DEBUG|INFO|WARNING|ERROR)$")
    low_stock_threshold: int = Field(default=10, ge=0)

    @field_validator("database_url")
    @classmethod
    def use_psycopg3_driver(cls, value: str) -> str:
        # The CloudNativePG operator gives us "postgresql://user:pw@host/db".
        # SQLAlchemy reads that as "use psycopg2", but we install psycopg 3,
        # so we rewrite the scheme. Small, explicit, tested (see tests).
        for prefix in ("postgresql://", "postgres://"):
            if value.startswith(prefix):
                return "postgresql+psycopg://" + value[len(prefix):]
        return value


@lru_cache
def get_settings() -> Settings:
    # lru_cache = read env once, reuse the same object (cheap singleton).
    return Settings()
