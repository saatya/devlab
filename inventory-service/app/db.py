"""Database plumbing: engine, session factory, and the FastAPI dependency.

Key ideas:
- ONE engine per process (it owns the connection pool). Create it at startup.
- ONE session per request (a unit of work). Open it, use it, close it.
- The dependency below guarantees the session is closed and rolled back on error,
  even if the endpoint raises. That is the "try/finally" pattern you will see
  in every language: Java's try-with-resources, Python's context managers.
"""

from collections.abc import Iterator

from fastapi import Request
from sqlalchemy import Engine, create_engine
from sqlalchemy.orm import DeclarativeBase, Session, sessionmaker


class Base(DeclarativeBase):
    """Parent class of every ORM model. Holds the table metadata."""


def build_engine(url: str) -> Engine:
    if url.startswith("sqlite"):
        # SQLite is single-file; FastAPI may use the connection from another thread.
        return create_engine(url, connect_args={"check_same_thread": False})
    # pool_pre_ping: test a pooled connection before use (survives DB failover).
    # pool_timeout: fail fast (5s) instead of hanging when the pool is exhausted.
    return create_engine(url, pool_pre_ping=True, pool_size=5, max_overflow=5, pool_timeout=5)


def build_session_factory(engine: Engine) -> sessionmaker[Session]:
    # expire_on_commit=False lets us read attributes after commit when building responses.
    return sessionmaker(bind=engine, expire_on_commit=False)


def get_session(request: Request) -> Iterator[Session]:
    """FastAPI dependency: one session per HTTP request."""
    session: Session = request.app.state.session_factory()
    try:
        yield session
    except Exception:
        session.rollback()
        raise
    finally:
        session.close()
