# ADR-001: Settings and index for the search by name

- **Status:** Proposed (accept it when the open runs below are measured)
- **Last updated:** 2026-12-30

## Context

`GET /api/products?name=...` finds products by their exact name. We want to know how many of these searches per second the app can handle with **p99 of at most 500 ms and at most 1 % failed requests**, with which settings, and how much the index `ix_products_name` on `products.name` gains.

Unless a run says otherwise, all runs use:

| Condition | Value |
|---|---|
| Command, run in `loadtest` | `docker compose run --rm jmeter by-name` |
| Products in the database | 100,000 |
| Load | 20 to 400 requests/s, +20 every 30 s, after a 40 s warm-up |

## Settings

One row per combination of values in [loadtest/.env](../loadtest/.env). Add a row when you change any of them.

| ID | APP_REPLICAS | APP_CPUS | APP_MEMORY | TOMCAT_MAX_THREADS | DB_POOL_SIZE | POSTGRES_CPUS | POSTGRES_MEMORY | POSTGRES_MAX_CONNECTIONS |
|---|---|---|---|---|---|---|---|---|
| S1 | 1 | 0.5 | 500m | 5 | 3 | 0.5 | 300m | 20 |
| S2 | 1 | 0.5 | 500m | 5 | 3 | 0.5 | 300m | 20 |

## Results

Capacity is the highest load that stayed within the limits. The numbers come from `capacity.txt` of the run.

| Settings | Index | Capacity (requests/s) | p99 at capacity (ms) | First failed load (requests/s) | p99 at failed load (ms) | Run | Notes |
|---|---|---|---|---|---|---|---|
| S1 | no | 20 | 90 | 40 | 643 | `20261230-134031-by-name-with-no-index` | |
| S2 | yes | 20| 22| 400| 166|20261230-141102-by-name-with-index |  |
| S2 | no | | | | | | To be measured |
| S2 | yes | at least 380 | 107 | 400 | 2719 | `20261230-132457-by-name` | Other work ran on the computer during the 400 step, so that failure is not reliable. Repeat with a higher `CAPACITY_MAX_RPS` |

Compare only rows with the same settings ID. The two measured rows differ in the index **and** in threads and pool size, so they don't yet show the gain of the index alone.

## Decision

- **Index:** keep `ix_products_name`. In PostgreSQL, one search took about 0.1 ms with it and about 127 ms without it, because without it the whole table is read.
- **Settings:** not decided yet. Choose between S1 and S2 when both are measured with the index.

## Consequences

- Every write to `products` also updates the index. How much this costs is not measured yet; the mixed test (`docker compose run --rm jmeter capacity`) shows it.
- The index serves only exact, case-sensitive names, not "contains" or case-insensitive searches.
- The `prod` profile doesn't create or check the index. An existing production database needs it created by hand.

## Add a run

1. Change [loadtest/.env](../loadtest/.env) if needed, and restart the load test stack so that the new values apply.
2. Check whether the index exists (run in `loadtest`):

   ```bash
   docker compose exec postgres psql -U eshop -d eshop -c "\d products"
   ```

   The commands to drop and create it are in the [load test README](../loadtest/README.md#compare-with-and-without-an-index).
3. Run the test with nothing else busy on the computer.
4. Add a row to **Settings** if the combination is new, and fill in or add a row in **Results**.
5. Update **Decision**, **Status** and **Last updated** if the result changes them.
