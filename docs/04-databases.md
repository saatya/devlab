# Lab 4: Databases and SQL

Branch: `feat/lab4-sql`. Most backend bugs that reach production are data bugs: lost updates, missing indexes, migrations that lock a table, N+1 queries. This lab uses PostgreSQL, the default choice for new services.

## Start a local database

```bash
docker compose up -d postgres            # from the repo root
psql -h localhost -U inventory inventory # no password: trust auth, bound to 127.0.0.1 only
```

Create the inventory schema with the real migration, then load data:

```bash
cd inventory-service
python3.13 -m venv .venv && source .venv/bin/activate && pip install -r requirements-dev.txt
INVENTORY_DATABASE_URL=postgresql://inventory@localhost:5432/inventory alembic upgrade head
```

```sql
-- in psql
\dt                           -- list tables
\d products                   -- columns, indexes, constraints
INSERT INTO products (sku, name, unit_price, stock)
SELECT 'SKU-' || g, 'Item ' || g, (random()*100)::numeric(12,2), (random()*50)::int
FROM generate_series(1, 100000) AS g;      -- 100k rows in one statement
ANALYZE products;                           -- refresh planner statistics
```

## 1. Querying (write each before looking at the hint)

1. The 10 most expensive products. *(ORDER BY ... DESC LIMIT 10)*
2. How many products have zero stock?
3. Total inventory value (`sum(unit_price * stock)`).
4. Create a few reservations through the API (Lab 5) or by hand, then: units reserved per SKU, using `JOIN reservation_lines` and `GROUP BY sku`.
5. Products that were **never** reserved. *(LEFT JOIN ... WHERE rl.id IS NULL, or NOT EXISTS)*
6. Each SKU's share of total reserved units, using a **window function**: `sum(quantity) OVER ()`.

Join types in one line each: **INNER** = only matches; **LEFT** = all left rows, NULLs where no match; **FULL** = everything from both; **CROSS** = every combination (rarely what you want).

## 2. Indexes and EXPLAIN

```sql
EXPLAIN ANALYZE SELECT * FROM products WHERE name = 'Item 77777';
-- "Seq Scan": reads all 100k rows
CREATE INDEX idx_products_name ON products (name);
EXPLAIN ANALYZE SELECT * FROM products WHERE name = 'Item 77777';
-- "Index Scan": jumps straight to the row. Compare the times.
```

Rules of thumb:
- Index columns used in `WHERE`, `JOIN ... ON`, and `ORDER BY` of frequent queries.
- PostgreSQL indexes primary keys and UNIQUE columns automatically, but **not foreign keys**. That's why both migrations in this repo add FK indexes by hand.
- Composite index `(customer_id, created_at DESC)` serves "this customer's orders, newest first" (see `V1__create_orders.sql`). Column order matters: it does NOT help a query filtering only on `created_at`.
- Every index slows writes slightly and uses disk. Don't index everything.
- Creating an index on a big live table: `CREATE INDEX CONCURRENTLY` avoids blocking writes.

## 3. Transactions and isolation

A transaction is all-or-nothing (**A**tomic), leaves constraints valid (**C**onsistent), is isolated from concurrent transactions to a configurable degree (**I**solation), and survives crashes once committed (**D**urable).

Open **two psql windows** (A and B) and run side by side:

```sql
-- A                                         -- B
BEGIN;
UPDATE products SET stock = stock - 1
 WHERE sku = 'SKU-1';
                                             BEGIN;
                                             UPDATE products SET stock = stock - 1
                                              WHERE sku = 'SKU-1';   -- waits! row is locked by A
COMMIT;
                                             -- B continues now, sees A's result
                                             COMMIT;
```

Now the classic **lost update** (what happens without locking):

```sql
-- A: BEGIN; SELECT stock FROM products WHERE sku='SKU-2';   -- say 5
-- B: BEGIN; SELECT stock FROM products WHERE sku='SKU-2';   -- also 5
-- A: UPDATE products SET stock = 4 WHERE sku='SKU-2'; COMMIT;   -- app computed 5-1 in code
-- B: UPDATE products SET stock = 4 WHERE sku='SKU-2'; COMMIT;   -- also 5-1: one sale LOST
```

Three fixes, all used in this repo:

| Technique | How | Used in |
|---|---|---|
| **Pessimistic lock** | `SELECT ... FOR UPDATE` then update | `InventoryService.reserve()` via `with_for_update()` |
| **Optimistic lock** | `version` column; `UPDATE ... WHERE id=? AND version=?`; 0 rows updated = someone else won → retry or 409 | `Order` entity's `@Version` |
| **Atomic statement** | `UPDATE products SET stock = stock - 1 WHERE sku=? AND stock >= 1` (check + write in one statement) | exercise below |

Pessimistic is better under high contention (hot items); optimistic is better when conflicts are rare (editing an order).

**Deadlock**: A locks row 1 then wants row 2; B locks row 2 then wants row 1. Postgres detects it and kills one. Prevention: always lock in the same order. `reserve()` sorts SKUs before locking for exactly this reason.

## 4. Migrations

- Schema changes are code: versioned files (Flyway `V1__...sql`, Alembic `0001_...py`), reviewed in PRs, applied automatically.
- **Never edit a migration that already ran.** Add a new one.
- During a rolling deploy, old and new code run against the same schema at the same time. So use **expand → migrate → contract**: (1) add the new nullable column, deploy code that writes both; (2) backfill; (3) deploy code that reads the new one; (4) drop the old column in a later release.

Try it: write `0002_add_product_category.py` adding a nullable `category` column. `alembic revision -m "add category"` creates the file; fill `upgrade()`/`downgrade()`; run `alembic upgrade head`, then `alembic downgrade -1`, then upgrade again.

## 5. Connection pools

Opening a DB connection is slow, so apps keep a **pool** (HikariCP in Java, SQLAlchemy's pool in Python). Capacity math you must be able to do: `pods × pool size ≤ Postgres max_connections` (default 100). 6 order pods × 10 = 60, plus 5 inventory pods × 10 = 50 → **110 > 100: outage at scale-out.** Fixes: smaller pools, PgBouncer (CloudNativePG has a `Pooler` CRD for it), or a bigger `max_connections`.

## Exercises
1. Rewrite `adjust_stock` to use a single atomic `UPDATE ... WHERE stock + :delta >= 0 RETURNING stock`. What does it return when stock would go negative? Add a test.
2. Write the SQL for "top 5 SKUs by reserved units in the last 7 days" and add the index that makes it fast. Prove it with `EXPLAIN ANALYZE`.
3. Reproduce a deadlock in two psql windows. Read the error message Postgres gives.

## Explain it out loud
- Pessimistic vs optimistic locking: when each?
- Why doesn't a unique constraint + "check then insert" in code give the same guarantee as the constraint alone?
- What is the N+1 query problem and how do `@EntityGraph` (Java) and `lazy="selectin"` (SQLAlchemy) address it?
