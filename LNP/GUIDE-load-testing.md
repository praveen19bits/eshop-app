# Load testing guide: which test, what we found, what to do

- **Last updated:** 2026-12-31
- **Use it when:** you want to load test an API, or the app is slow or failing under load
- **Details:** [load test README](../loadtest/README.md) (commands and settings), [scenario 001](SCENARIO-001-db-pool-timeout.md) (burst), [ADR-001](ADR-001-search-by-name-sizing.md) (sizing)

## The short version

1. **Choose the test by your question**, see [Which test?](#which-test)
2. **Find what is at its limit** before you change a setting. The layer that shows the error is often not the cause.
3. **Change one thing, then run the same test again.**

What our runs showed, with one missing index as the example:

| | Without the index | With the index |
|---|---|---|
| `by-name`: load it can handle (100,000 products) | about 20 requests/s | at least 400 requests/s |
| `burst`: failed requests at 50 requests/s (300,000 products) | 78 % | 0 % |

The error said "no database connection available". The cause was a slow query. More threads or connections were not needed.

## Which test?

| Your question | Test | Command (in `loadtest`) |
|---|---|---|
| How does the app feel for 20, 100 or 400 active users? | Users | `docker compose run --rm jmeter` |
| How many requests per second can the whole API handle? | Capacity | `docker compose run --rm jmeter capacity` |
| How many can **one** endpoint handle? Did my query or index change help? | By name | `docker compose run --rm jmeter by-name` |
| What breaks, and how, when a known load is too high? | Burst | `docker compose run --rm jmeter burst <label>` |

Typical situations:

| Situation | Use | Why |
|---|---|---|
| Before a release: is it slower than the last version? | Capacity, before and after | One number to compare |
| Added an index or rewrote a query | By name, before and after | Other requests don't hide the effect |
| Marketing expects 10,000 users | Burst with the calculated rate | Tests exactly that load |
| Production shows timeouts or 500s | Burst at the production rate | Doesn't stop early, so you see the whole failure |
| Choosing threads, pool size or replicas | Capacity, one run per setting | Shows whether the limit really moved |
| Checking response times for normal use | Users | Users pause and wait, as people do |

### What we have run so far

| Test | Run? |
|---|---|
| By name | Yes: three complete runs |
| Burst | Yes: without and with the index |
| Users | No results kept |
| Capacity (mixed requests) | No results kept. **Do this next:** it also shows what the index costs on writes |

## The most important difference: who controls the load?

| | Users | Capacity, by name, burst |
|---|---|---|
| You set | Number of users | Requests per second |
| When the app gets slow | Users wait, so **fewer** requests are sent | Requests **keep coming** and pile up |
| Good for | A realistic feel | Finding the limit and seeing the failure |

**Example:** 100 users pause 0.5 s between requests.

- Response time 0.1 s: `100 / (0.5 + 0.1)` = 167 requests/s
- Response time 2 s: `100 / (0.5 + 2)` = 40 requests/s

The slow app received only a quarter of the load, so it looks healthier than it is. With the users test, always look at the response time and the requests per second together.

## The four tests

### 1. Users

```text
users:  20 → 40 → 60 ... → 400     (+20 every 40 s, 13 min 20 s)
```

- **Requests:** a mix of read, list, search and write
- **Settings:** `START_USERS`, `STEP_USERS`, `STEP_SECONDS`, `MAX_USERS`, `THINK_TIME_...` in [.env](../loadtest/.env)
- **Look at:** response time at each number of users
- **Remember:** `START_USERS=20` means 20 users, **not** 20 requests/s

### 2. Capacity

```text
requests/s:  20 → 40 → 60 ... → 400     (+20 every 30 s, stops when overloaded)
```

- **Requests:** the same mix as the users test
- **Settings:** `CAPACITY_STEP_RPS`, `CAPACITY_MAX_RPS`, `CAPACITY_STEP_SECONDS`
- **Stops when:** p99 is above `MAX_P99_MS` (500 ms), or more than 1 % fail
- **Look at:** the last line of `capacity.txt`

### 3. By name

The capacity test, but only with `GET /api/products?name=...`. Our results, all with 100,000 products and 0.5 CPU each for the app and PostgreSQL:

| Index | Threads / pool | Capacity | p99 there | Run |
|---|---|---|---|---|
| no | 5 / 3 | **20/s** (failed at 40/s, p99 643 ms) | 90 ms | `20261230-134031-by-name-with-no-index` |
| yes | 5 / 3 | **at least 400/s** | 166 ms | `20261230-141102-by-name-with-index` |
| yes | 20 / 10 | **at least 400/s** | 193 ms | `20261230-142934-by-name` |

- **Rows 1 and 2:** only the index changed, and capacity rose at least 20 times.
- **Rows 2 and 3:** more threads and connections made no visible difference up to 400/s. The limit was never reached, so to compare these settings, raise `CAPACITY_MAX_RPS` first.

### 4. Burst

```text
requests/s:  50 → 50 → 50     (constant for 60 s, never stops early)
```

- **Settings:** [burst.env](../loadtest/burst.env). They need `$env:COMPOSE_ENV_FILES = ".env,burst.env"`, see [scenario 001](SCENARIO-001-db-pool-timeout.md#run-it)
- **Look at:** `burst.txt`

Our results with 300,000 products, 200 threads and a pool of 10:

| | No index | With index |
|---|---|---|
| 200 OK / 500 error | 660 / 2,340 | 3,000 / 0 |
| p50 of the 200s | 11.5 s | 4 ms |
| Connection held per search | about 1,220 ms | about 5 ms |
| Connections in use, of 10 | 10 | 2 |
| Waiting for a connection | 190 | 0 |
| Busy Tomcat threads, of 200 | 200 | 2 |
| PostgreSQL CPU, of its limit | 100 % | about 12 % |

## The calculations

### Users to requests per second

```text
requests/s = users / seconds between two requests of one user
```

| Users | One request every | Requests/s |
|---|---|---|
| 10,000 | 200 s | 50 |
| 10,000 | 10 s | 1,000 |
| 4,000 | 200 s | 20 |

"10,000 users" alone says nothing. Always ask how often each one sends a request.

### How much the pool can handle

```text
requests/s = connections / seconds each request holds one
```

| | Calculation | Result |
|---|---|---|
| No index | 10 / 1.22 s | about 8/s, but 50 arrived |
| With index | 10 / 0.005 s | about 2,000/s in theory; the CPU is the limit long before |

A larger pool helps only if the database has CPU left. If it doesn't, each query just gets slower.

### Will the pool timeout happen?

```text
longest wait = (Tomcat threads - pool size) / requests the database can do per second
```

| Threads / pool | Database can do | Longest wait | Above 5 s? |
|---|---|---|---|
| 20 / 10 | 36/s | 0.3 s | No: requests wait for a Tomcat thread instead |
| 200 / 10 | 8/s | 24 s | **Yes: 500 errors** |

So with few threads you may never see a pool timeout, although the app is just as overloaded. Look at both queues.

### Connections PostgreSQL needs

```text
POSTGRES_MAX_CONNECTIONS >= APP_REPLICAS x DB_POOL_SIZE + 10
```

Example: 2 replicas with a pool of 10 need at least 30.

## How a request waits

```mermaid
flowchart LR
    A["Request"] --> B["1. Queue for a<br/>Tomcat thread"]
    B --> C["2. Queue for a<br/>DB connection"]
    C --> D["3. Query runs<br/>in PostgreSQL"]
    D --> E["Response"]
```

A slow step 3 fills queue 2, and then queue 1. **Follow the problem from right to left.**

| Where | Limit | What happens at the limit |
|---|---|---|
| 1. Tomcat thread | `TOMCAT_MAX_THREADS` | Requests wait, practically without a limit. No error, only slow |
| 2. DB connection | `DB_POOL_SIZE` | Requests wait up to `DB_POOL_CONNECTION_TIMEOUT_MS`, then fail with a 500 |
| 3. Query | PostgreSQL's CPU | All queries get slower. The app sets no time limit for a query |

This is why the 500s in our burst took about 12 s and not 5 s: the requests waited in queue 1 first.

### Settings that are easy to confuse

| Setting | It is | It is not |
|---|---|---|
| `DB_POOL_CONNECTION_TIMEOUT_MS` | Longest wait to **get** a connection | A limit for how long a query runs |
| `TOMCAT_CONNECTION_TIMEOUT_MS` | Longest wait for a connected client to **send** its request | A limit for how long a request is processed |
| `TOMCAT_KEEP_ALIVE_TIMEOUT_MS` | How long an idle connection stays open for the next request | A limit for a running request |
| `TOMCAT_ACCEPT_COUNT` | Connections waiting outside Tomcat, once 8,192 are open | The queue for busy threads |

## What to do: from symptom to action

Open the dashboard link in `dashboard.txt` of the run and check in this order. The first match is usually the cause.

| # | What you see | Likely cause | Action |
|---|---|---|---|
| 1 | "CPU of PostgreSQL" at its limit | Expensive or too many queries | Find the query in "Most expensive statements". See [Fix a slow query](#fix-a-slow-query) |
| 2 | Pool fully in use, connections held **long**, PostgreSQL CPU low | The transaction waits for something else: a remote call, a lock, slow code | Move remote calls out of the transaction, shorten it, check "Locks" |
| 3 | Pool fully in use, connections held **briefly**, PostgreSQL CPU low | The pool is really too small | Raise `DB_POOL_SIZE` in small steps. Check the PostgreSQL limit above |
| 4 | "CPU of the app replicas" at its limit | The app itself is the limit | Find the expensive code with a profiler, then raise `APP_CPUS` or `APP_REPLICAS`. More threads don't help |
| 5 | All Tomcat threads busy, pool free, both CPUs low | Threads wait for something slow, such as another service | Set timeouts for that service, then consider more threads or virtual threads |
| 6 | Much time in garbage collection, or the app container restarts | Too little memory | Look for large results in memory, then raise `APP_MEMORY` |
| 7 | "JMeter sent too little" | The test is the limit, not the app | Raise `JMETER_CPUS` or `CAPACITY_MAX_IN_FLIGHT` |

Row 1 is what we measured. Rows 2 to 7 are general practice and **not yet tested in this app**.

### Fix a slow query

1. Look at the plan:

   ```powershell
   docker compose exec postgres psql -U eshop -d eshop -c "EXPLAIN ANALYZE SELECT * FROM products WHERE name = 'Product 42'"
   ```

   `Seq Scan` on a large table means that every row is read. `Index Scan` is what you want when you look for a few rows.
2. Choose the fix:

   | Problem | Fix |
   |---|---|
   | Searched column has no index | Create one |
   | Many small queries per API call (N+1) | Load the data with one query. Check "Database queries per API call" |
   | Too many rows returned | Use pages, or select fewer columns |
   | Same data read again and again | Cache it, after the query itself is fast |

3. In production, create the index without blocking writes: `CREATE INDEX CONCURRENTLY ...`
4. Run the same test again.

**The `prod` profile neither creates nor checks an index.** `@Index` in the entity isn't enough: create the index in the production database yourself, and check with `\d products`.

### Common reactions that don't fix it

| Reaction | Why not |
|---|---|
| More Tomcat threads | More requests wait for the same 10 connections |
| Larger pool while PostgreSQL's CPU is full | More queries share the same CPU, so each gets slower |
| Longer pool timeout | Users wait longer for the same overload |
| Shorter pool timeout | Fails faster, which protects the app, but doesn't make it faster |

### When you can't fix the cause right away

- Limit the incoming requests, for example in nginx.
- Fail fast: a shorter pool timeout, and a **503** with `Retry-After` instead of a 500.
- Limit how long a query may run, so one bad query can't hold connections forever.

None of these are in the app yet. Today a pool timeout returns a general 500. The real reason is only in the log:

```powershell
docker compose logs app | Select-String "Connection is not available" | Select-Object -First 3
```

```text
HikariPool-1 - Connection is not available, request timed out after 5001ms (total=10, active=10, idle=0, waiting=25)
```

All 10 connections were in use, and 25 other threads were waiting.

## Checklist for a fair comparison

**Before**

- [ ] Write down the question and what you expect
- [ ] Change only **one** thing between two runs
- [ ] Same `SEED_PRODUCTS`, load and CPU limits. Our `by-name` and `burst` runs can't be compared directly: the products, load, threads and pool differ
- [ ] Check the index with `\d products`. `settings.txt` doesn't record it
- [ ] Check the active settings: `docker compose exec app env | Select-String "TOMCAT|DB_POOL"`
- [ ] Close other heavy programs

**After**

- [ ] Look at p99 and failures, not only at the average
- [ ] Were requests **answered** as fast as they were **sent**?
- [ ] "Limit was not reached"? Then you know only a minimum. Raise `CAPACITY_MAX_RPS`
- [ ] Repeat important runs. Ours are single runs
- [ ] Write down the result folder and the conclusion

**Traps we met**

| Trap | Explanation |
|---|---|
| Index is back after `docker compose down -v` | A new database volume always starts with the index |
| Grafana data is gone after `down -v` | Dashboard links of old runs are empty. The files in `results` stay |
| Burst settings have no effect | `COMPOSE_ENV_FILES` is valid only in the terminal where you set it. Remove it afterwards |
| Failures in the last step of an early stop | JMeter closes the open requests ("Socket closed"). In our `by-name` run without the index, all 19 failures were these, not errors of the app |
| Results differ from production | The containers have only 0.5 CPU. Use the numbers to compare, not as production capacity |

## Tests we don't have yet

| Test | Finds | How to start (not tried yet) |
|---|---|---|
| Soak: normal load for hours | Memory leaks, connections that are never returned | Burst with a safe rate and `BURST_SECONDS=7200` |
| Spike: low, suddenly high, low again | Whether the app recovers by itself | Needs a new load shape |
| Failure: stop PostgreSQL or one replica during the load | Whether timeouts and restarts work | Burst, then `docker compose stop postgres` in a second terminal |

## Template for the next scenario

```markdown
# Scenario NNN: <title>

- **Question:** What do we want to know?
- **Test and load:** <users | capacity | by-name | burst>, <rate>, <duration>
- **Settings:** threads, pool, CPU, products
- **The one difference between the runs:**
- **Expected:**

| | Run 1 | Run 2 |
|---|---|---|
| Capacity, or 200s / errors | | |
| p50 / p99 | | |
| PostgreSQL CPU / app CPU | | |
| Connections in use / waiting | | |
| Busy threads / waiting | | |
| Result folder | | |

- **What was at its limit:**
- **Action:**
- **Conclusion:**
```
