# Scenario 001: 10,000 users and 10 database connections

- **Status:** Done, one run of each case on 2026-12-31. The index alone turned the failure into a success
- **Last updated:** 2026-12-31
- **Idea from:** [What Really Happens When 10,000 Users Hit Your Java App?](https://www.youtube.com/watch?v=ZufX-i50OCY)

## Goal

Run the **same load twice** and change only one thing, the index on `products.name`:

| Case | Index | Expected result |
|---|---|---|
| 1. Fail | no | Slow searches hold all 10 connections. Other requests wait 5 s for one, give up, and get a 500 |
| 2. Success | yes | Searches take milliseconds. The same 10 connections are enough and nothing fails |

It shows that the failing layer (the connection pool) is not the root cause (a slow query).

## The load

"10,000 users" doesn't mean 10,000 requests at the same moment. People read and think between two clicks. Here each user searches once every 200 s on average:

```text
10,000 users / 200 s = 50 requests per second, for 60 s = 3,000 requests
```

Every request is `GET /api/products?name=Product <random number>`. JMeter sends them at this rate even when the app is slow, as independent users would. It doesn't start 10,000 threads; it sends the requests that 10,000 users would cause.

## Settings

They are in [loadtest/burst.env](../loadtest/burst.env), which is loaded on top of [loadtest/.env](../loadtest/.env). Both cases use the same values.

| Setting | Value | Why |
|---|---|---|
| `TOMCAT_MAX_THREADS` | 200 | As in the video, and Spring Boot's default |
| `DB_POOL_SIZE` | 10 | As in the video, and Hikari's default |
| `DB_POOL_CONNECTION_TIMEOUT_MS` | 5000 | A request gives up after waiting 5 s for a connection |
| `SEED_PRODUCTS` | 300000 | Without the index, each search reads all of them |
| `APP_CPUS`, `POSTGRES_CPUS` | 0.5 each | As in the earlier runs |
| `APP_MEMORY` | 768m | Room for 200 threads |
| `TIMEOUT_MS` | 30000 | JMeter waits longer than the app, so we see the app's own error |

### Why not the settings in `.env`?

With 20 threads and 10 connections the pool timeout **can't happen**. An [earlier run](ADR-001-search-by-name-sizing.md) without the index, with 100,000 products, answered about 36 searches per second:

| | `.env`: 20 threads, 100,000 products | This scenario: 200 threads, 300,000 products |
|---|---|---|
| Searches the database can do | about 36 per second (measured) | about 12 per second (estimate: three times the rows, a third of the speed) |
| Most threads waiting for a connection | 20 - 10 = 10 | 200 - 10 = 190 |
| Wait of the last one | 10 / 36 = 0.3 s | 190 / 12 = 16 s |
| Longer than the 5 s timeout? | No | **Yes** |

With few threads, the other requests wait in Tomcat's queue instead, which has no 5 s limit.

## What should happen

### Case 1: without the index

```mermaid
flowchart TD
    A["50 searches per second arrive"] --> B["Each search reads 300,000 rows.<br/>The database can do about 12 per second"]
    B --> C["All 10 connections are in use"]
    C --> D["190 threads wait for a connection"]
    D --> E["After 5 s they give up: 500"]
    D --> F["All 200 Tomcat threads are busy"]
    F --> G["New requests wait in Tomcat's queue"]
```

| Time | Expected |
|---|---|
| First second | The 10 connections are used up |
| About 5 s | Nearly all 200 threads are busy, most of them waiting for a connection |
| Just after 5 s | The first requests fail with 500. From here, about 12 per second succeed and about 28 per second fail |
| Until 60 s | Requests also wait for a Tomcat thread, so even failing takes longer and longer |
| After 60 s | The app works off the queue and recovers by itself |

### Case 2: with the index

PostgreSQL finds the row directly. The earlier runs handled 400 of these searches per second with 100,000 products and smaller or equal pools, so 50 per second should be easy. Expect only a few connections in use, no waiting and no errors.

### Expected and measured

The expected values were calculated before the runs. The measured ones come from `burst.txt` and, for CPU and connection times, from Prometheus.

| | Case 1 expected | Case 1 measured | Case 2 expected | Case 2 measured |
|---|---|---|---|---|
| 200 OK | about a quarter to a third | **660 (22 %)** | all 3,000 | **3,000 (100 %)** |
| 500 server error | most of the rest | **2,340 (78 %)** | 0 | **0** |
| Gave up waiting for a connection | about the number of 500s | 2,340 | 0 | 0 |
| p50 of the 200s | seconds | 11,457 ms | below 20 ms | 4 ms |
| p99 of the 200s | | 20,778 ms | | 67 ms |
| Average time a connection is held | | about 1,220 ms | | about 5 ms |
| Most connections in use | 10 | 10 | below 10 | 2 |
| Most waiting for a connection | about 190 | 190 | 0 or close to it | 0 |
| Most busy Tomcat threads | 200 | 200 | below 20 | 2 |
| Most waiting for a Tomcat thread | hundreds | 575 | 0 | 0 |
| PostgreSQL CPU, limit 0.5 | at its limit | 0.50 (100 %) | low | about 0.06 (12 %) |
| App CPU, limit 0.5 | | up to 0.48 (95 %) | | about 0.3 (60 %) |
| Result folder | | `20261231-043937-burst-no-index` | | `20261231-051812-burst-with-index` |

The database was slower than estimated in case 1: 10 connections / 1.22 s = about 8 searches per second, not 12.

## Run it

Run everything in the folder `loadtest`, in **one and the same terminal**. Each case takes a few minutes, including the seeding and the waits.

### 1. Load the settings of the scenario

PowerShell:

```powershell
cd loadtest
$env:COMPOSE_ENV_FILES = ".env,burst.env"
```

Bash:

```bash
cd loadtest
export COMPOSE_ENV_FILES=.env,burst.env
```

In another terminal, or without this variable, Docker Compose would put the settings of `.env` back.

### 2. Start the app with them

```bash
docker compose up -d --build --wait
docker compose restart grafana
```

Check the settings on the [dashboard](http://localhost:13001), row "Tomcat" (200 threads) and row "HikariCP" (10 connections, 5 s).

### 3. Case 1: make it fail

Remove the index and check that it is gone. The list must not contain `ix_products_name`:

```bash
docker compose exec postgres psql -U eshop -d eshop -c "DROP INDEX IF EXISTS ix_products_name"
docker compose exec postgres psql -U eshop -d eshop -c "\d products"
```

Run the load. It replaces all products first:

```bash
docker compose run --rm jmeter burst no-index
```

See how PostgreSQL searches now. Expect a `Seq Scan` or `Parallel Seq Scan`:

```bash
docker compose exec postgres psql -U eshop -d eshop -c "EXPLAIN ANALYZE SELECT * FROM products WHERE name = 'Product 42'"
```

See the error in the log of the app. The API returns only a general 500, without internals:

```bash
docker compose logs app --since 10m | grep -m 3 "Connection is not available"
```

PowerShell: replace the part after `|` with `Select-String "Connection is not available" | Select-Object -First 3`.

### 4. Case 2: fix the cause

Create the index. **Change nothing else:**

```bash
docker compose exec postgres psql -U eshop -d eshop -c "CREATE INDEX ix_products_name ON products (name)"
docker compose run --rm jmeter burst with-index
docker compose exec postgres psql -U eshop -d eshop -c "EXPLAIN ANALYZE SELECT * FROM products WHERE name = 'Product 42'"
```

The plan now shows an `Index Scan`.

### 5. Compare

Each run has a folder `loadtest/results/<time>-burst-no-index` or `...-with-index`:

| File | Content |
|---|---|
| `burst.txt` | The answers by status, their times, and the highest values in the app. Copy them into the table above |
| `requests.txt` | Examples of successful and failed requests with their response |
| `dashboard.txt` | Link to the dashboard with exactly this run |
| `settings.txt` | The settings of the run |

### 6. Go back to the normal settings

The index must exist again, which it does after case 2.

PowerShell: `Remove-Item Env:COMPOSE_ENV_FILES`. Bash: `unset COMPOSE_ENV_FILES`. Then:

```bash
docker compose up -d --wait
```

The next test seeds the number of products in `.env` again.

## What to watch on the dashboard

In this order, because this is how the problem moves through the app:

| Panel | Row | Case 1 | Case 2 |
|---|---|---|---|
| CPU of PostgreSQL | CPU and memory of the containers | At the limit: **the root cause is here** | Low |
| Time a database connection is held | HikariCP | High | Milliseconds |
| Database connections: in use and idle | HikariCP | "in use" on the line of the maximum | Far below |
| Requests waiting for a database connection | HikariCP | Rises to about 190 | About 0 |
| Requests that gave up waiting for a connection | HikariCP | **Above 0** | 0 |
| Tomcat request threads: busy and created | Tomcat | "busy" on the line of the maximum | Low |
| Requests waiting for a Tomcat thread | Tomcat | Rises | 0 |
| Failed requests | Overview | High | 0 |

## Optional: the fix that doesn't work

A larger pool is the obvious reaction to "Connection is not available". Try it without the index:

```powershell
$env:DB_POOL_SIZE = 50; $env:POSTGRES_MAX_CONNECTIONS = 70
docker compose up -d --wait
docker compose exec postgres psql -U eshop -d eshop -c "DROP INDEX IF EXISTS ix_products_name"
docker compose run --rm jmeter burst no-index-pool-50
```

Expected: still many 500s. The database has the same 0.5 CPU, so 50 searches share what 10 shared before and each takes about five times as long. The last of 150 waiting threads would wait 150 / 12 = 12 s, still more than 5 s. The bottleneck has only moved into the database.

Undo it, and **create the index again**:

```powershell
Remove-Item Env:DB_POOL_SIZE, Env:POSTGRES_MAX_CONNECTIONS
docker compose up -d --wait
docker compose exec postgres psql -U eshop -d eshop -c "CREATE INDEX IF NOT EXISTS ix_products_name ON products (name)"
```

## Where this differs from the video

| The video says | In this app |
|---|---|
| Request 201 waits in the accept queue (100), and later ones are refused | Tomcat first queues requests inside, in a queue without a practical limit. The accept queue is used only when 8,192 connections are open. So here requests get slow or fail with 500, but are **not refused** |
| Redis takes load off the database | The app has no cache. The index fixes the cause here. A cache would be a separate scenario |

## If the result is different

| You see | Likely reason | Do |
|---|---|---|
| Case 1 has no 500s | The index still exists, or the settings of step 1 are not active | Check `\d products`, and the settings on the dashboard |
| Case 1 has few 500s | This computer searches faster than estimated | Raise `SEED_PRODUCTS` in `burst.env`, and run **both** cases again |
| Many "no answer" in case 1 | Requests waited longer than `TIMEOUT_MS` for a Tomcat thread | Lower the load: a higher `BURST_USER_PAUSE_SECONDS`, for both cases |
| "The settings of the burst are missing" | `COMPOSE_ENV_FILES` is not set in this terminal | Step 1 |
| `burst.txt` has far fewer requests than planned | JMeter could not keep up or was stopped | Look into `results.log` in the result folder |
| Case 2 has 500s | Something else is slow | Compare the CPU of the app and of PostgreSQL |

## Conclusion

Yes. Load, products, threads, pool and CPU limits were the same in both runs; only the index was different.

- **Root cause:** without the index, each search held a connection for about 1.2 s and kept PostgreSQL at its CPU limit. It could answer about 8 searches per second, but 50 arrived.
- **Symptom:** "Connection is not available, request timed out after 5001ms". All 2,340 errors were requests that never got a connection.
- **Fix:** with the index, a connection is held for about 5 ms. At most 2 of the 10 connections and 2 of the 200 threads were in use.

The pool and the thread count did not have to change. When a pool times out, look at how long connections are held before making the pool larger.

These are single runs. Case 2 also ran on an app that was already warm from case 1, but that can't explain a difference this large.
