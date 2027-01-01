# Load test

Runs the whole application in Docker, seeds the database, sends it a growing number of users with JMeter, and shows in Grafana what happens inside while the load is on.

You only need Docker. JMeter, Java and Grafana all run in containers. Run every command from this folder:

```bash
cd loadtest
```

## Quick start

```bash
docker compose up -d --build --wait    # 1. build and start everything except the load
docker compose run --rm jmeter         # 2. seed 1000 products, then run the load test
```

There are four tests. They share the settings, dashboard and database:

| Test | Command | Answers |
|---|---|---|
| Users | `docker compose run --rm jmeter` | How does the app feel for 20, 40 ... 400 users? |
| Capacity | `docker compose run --rm jmeter capacity` | How many requests per second can the backend handle? See [Capacity test](#capacity-test) |
| By name | `docker compose run --rm jmeter by-name` | The same, but only for the search by name. See [Search by name](#search-by-name) |
| Burst | `docker compose run --rm jmeter burst` | What happens when 10,000 users share 10 database connections? Needs other settings, see [the scenario](../LNP/SCENARIO-001-db-pool-timeout.md) |

Open the dashboard before step 2 and watch it live: **<http://localhost:13001>**

With the default settings the test with users takes 13 min 20 s. For a quick try of about a minute, see [Change settings for one run](#change-settings-for-one-run).

The test stops early when the p99 response time goes above `MAX_P99_MS` (800 ms), see [Stop at a latency limit](#stop-at-a-latency-limit).

Only JMeter ends after the test. Grafana and everything else keep running, so you can study the results. The test prints a dashboard link that shows exactly this run.

When you are done **with the dashboard too**:

```bash
docker compose --profile load down     # stop everything, keep the data
docker compose --profile load down -v  # stop everything and delete the data
```

## What runs

```mermaid
flowchart LR
    J["JMeter<br/>20 to 400 users"] --> N["nginx<br/>load balancer"]
    N --> A1["app replica 1"]
    N --> A2["app replica 2 ..."]
    A1 --> D[("PostgreSQL")]
    A2 --> D
    A1 & A2 --> R[("Redis<br/>cache")]
    A1 & A2 -.->|"JVM, Tomcat, HikariCP"| P["Prometheus"]
    D -.->|"postgres-exporter"| P
    J -.->|"live results"| O["OpenTelemetry<br/>collector"]
    K["Docker"] -.->|"CPU and memory<br/>of every container"| O
    O -.-> P
    P --> G["Grafana"]
```

| Address | What |
|---|---|
| <http://localhost:13001> | Grafana, opens on the load test dashboard. No login |
| <http://localhost:18081/api/products> | The API, through nginx |
| <http://localhost:19091> | Prometheus, for your own queries |

This is a separate Docker project, `eshop-loadtest`, with its own database and ports. It never touches the development database of `../compose.yaml`. Both share the same CPUs, so stop other heavy programs while you measure.

## Settings

All settings are in [.env](.env), each with a comment. The most important ones:

| Setting | Default | Meaning | Takes effect with |
|---|---|---|---|
| `START_USERS` | 20 | Users in the first step | `run` |
| `STEP_USERS` | 20 | Users added in each further step | `run` |
| `STEP_SECONDS` | 40 | Length of each step | `run` |
| `MAX_USERS` | 400 | Users in the last step | `run` |
| `THINK_TIME_MIN_MS`, `THINK_TIME_RANDOM_MS` | 250, 500 | Pause of a user before each request: 250 to 750 ms | `run` |
| `MAX_P99_MS` | 800 | Stop early when the p99 is above this. 0 = never | `run` |
| `P99_WINDOW_SECONDS`, `P99_WARMUP_SECONDS` | 20, 40 | Time span of the p99, and time to ignore at the start | `run` |
| `PERCENT_LIST`, `PERCENT_GET`, `PERCENT_NAME`, `PERCENT_WRITE` | 25, 45, 20, 10 | What users do | `run` |
| `SEED_PRODUCTS` | 1000 | Products in the database | `run` |
| `SEED_SALES` | 0 | Sales in the database, only for the test `bestsellers` | `run` |
| `APP_REPLICAS` | 2 | Number of app containers behind nginx | `up` |
| `APP_CPUS`, `APP_MEMORY` | 1, 768m | Limits of each replica | `up` |
| `TOMCAT_MAX_THREADS` | 200 | Most request threads of each replica | `up` |
| `TOMCAT_MIN_SPARE_THREADS` | 10 | Request threads each replica always keeps ready | `up` |
| `TOMCAT_ACCEPT_COUNT` | 200 | Connections that wait outside Tomcat once 8192 are open. Requests that wait for a busy thread are not in this queue | `up` |
| `TOMCAT_CONNECTION_TIMEOUT_MS` | 5000 | Longest wait for the request after a client has connected | `up` |
| `TOMCAT_KEEP_ALIVE_TIMEOUT_MS` | 60000 | Time an idle connection stays open. Keep it above the 15 s of nginx | `up` |
| `DB_POOL_SIZE` | 10 | Most database connections of each replica | `up` |
| `DB_POOL_MIN_IDLE` | 5 | Idle connections each replica keeps open | `up` |
| `DB_POOL_CONNECTION_TIMEOUT_MS` | 5000 | Longest wait for a free connection; then the request fails | `up` |
| `DB_POOL_MAX_LIFETIME_MS` | 1800000 | Age at which a connection is replaced | `up` |
| `POSTGRES_CPUS`, `POSTGRES_MEMORY` | 1, 1g | Limits of PostgreSQL | `up` |
| `POSTGRES_MAX_CONNECTIONS` | 100 | Most connections PostgreSQL accepts, see below | `up` |

**Takes effect with** tells you which command to repeat after a change: `docker compose up -d --wait` or `docker compose run --rm jmeter`.

> `POSTGRES_MAX_CONNECTIONS` must be at least `APP_REPLICAS` x `DB_POOL_SIZE` + 10. The app can open its whole pool under load; the other 10 are for the seed job, the metrics exporter and PostgreSQL itself. With 2 replicas and a pool of 10, use 30 or more.

The settings of the capacity test start with `CAPACITY_`, see [Capacity test](#capacity-test).

### Stop at a latency limit

Every second, the test calculates the p99 of all requests of the last `P99_WINDOW_SECONDS`. When it is above `MAX_P99_MS`, the test stops, writes the report, and prints the reason, the number of users and the requests per second at that moment.

The first `P99_WARMUP_SECONDS` don't count, and there must be at least 100 requests in the window. So the earliest stop is after 60 s with the default settings. Set `MAX_P99_MS=0` to always run all steps.

### Change settings for one run

A value set in the shell wins over `.env`. This runs all 20 steps in about a minute.

PowerShell (the value stays set until you remove it):

```powershell
$env:STEP_SECONDS = 3
docker compose run --rm jmeter
Remove-Item Env:STEP_SECONDS
```

Bash:

```bash
STEP_SECONDS=3 docker compose run --rm jmeter
```

### Change the number of replicas

Change `APP_REPLICAS` in `.env`, then:

```bash
docker compose up -d --wait
docker compose ps app
```

nginx and Prometheus find new replicas by themselves within seconds.

## All commands

| Task | Command |
|---|---|
| Start, or apply changed settings | `docker compose up -d --wait` |
| Rebuild after a change to the Java code | `docker compose up -d --build --wait` |
| Seed and run the load test | `docker compose run --rm jmeter` |
| Seed and run the capacity test | `docker compose run --rm jmeter capacity` |
| Seed and run the capacity test of the search by name | `docker compose run --rm jmeter by-name` |
| Seed and run the capacity test of the bestsellers | `docker compose run --rm jmeter bestsellers`, needs `SEED_SALES`, see [lesson 7](../LNP/caching/07-an-expensive-query.md) |
| Only seed the database | `docker compose run --rm seed` |
| Stop a running test early | `Ctrl+C` in its window |
| Status of all containers | `docker compose ps` |
| Logs of the app | `docker compose logs -f app` |
| Server errors seen by nginx, and which replica sent them | `docker compose logs lb` |
| SQL prompt | `docker compose exec postgres psql -U eshop -d eshop` |
| Stop, keep the data | `docker compose --profile load down` |
| Stop, delete the data | `docker compose --profile load down -v` |

## What the test does

1. **Seed.** Deletes all products of the load test database and creates `SEED_PRODUCTS` new ones, with 10 categories and `SEED_SALES` sales, so every run starts the same. ([seed.sql](postgres/seed.sql))
2. **Load.** Starts with 20 users and adds 20 every 40 s: 20, 40, 60 ... 400. ([products-load.jmx](jmeter/products-load.jmx)) Each user repeats, with a pause before every request:

| Share | Action | Requests |
|---|---|---|
| 45 % | Read a random product | `GET /api/products/{id}` |
| 25 % | List one of the first five pages, sorted by name | `GET /api/products?page=..&sort=name,asc` |
| 20 % | Find a random product by its exact name | `GET /api/products?name=Product 42` |
| 10 % | Create a product, update it, delete it | `POST`, `PUT`, `DELETE` |

3. **Report.** Writes a folder `results/<time>` (UTC, ignored by Git):

| File | Content |
|---|---|
| `report/index.html` | JMeter's HTML report. Open it in a browser |
| `settings.txt` | The settings of this run, to tell runs apart |
| `stopped.txt` | Why the test stopped early. Only there if it did |
| `dashboard.txt` | Link to the dashboard with the time span of this run |
| `requests.txt` | The first `REQUEST_SAMPLES` requests of every kind, and as many failed ones, with URL, headers, body and response. Filled from the first seconds of the test |
| `results.jtl` | Every single request, as CSV |
| `jmeter.log` | JMeter's log. Look here if a test does not start |

A slow app gets fewer requests, because users wait for the response before they continue. That is how real users behave, but it means that "requests per second" alone does not show a problem. Always look at the response time too.

## Capacity test

Finds the most requests per second that the backend can handle within the latency limit:

```bash
docker compose up -d --build --wait          # if it is not running yet
docker compose run --rm jmeter capacity
```

### How it differs from the test with users

| | Users | Capacity |
|---|---|---|
| You control | The number of users | The requests per second |
| Pause before a request | 250 to 750 ms | None |
| When the app gets slow | Users wait, so **fewer** requests are sent | New requests **keep coming** at the same rate |
| Result | Response time for a number of users | Capacity in requests per second |

The third row is the reason for a separate test. Users who wait take load off a slow app and hide its limit. Here the load does not depend on the app: when it can't keep up, requests pile up, the response time climbs quickly, and the limit is clear.

### What it does

1. **Seed.** The same as in the test with users.
2. **Warm up.** Sends `CAPACITY_STEP_RPS` requests per second for 60 s. These are not measured. Then waits until the app has finished all of them, also those that JMeter gave up on, so that they don't slow down the measurement.
3. **Measure.** Sends 20 requests per second for 30 s, then 40, 60 ... up to 400. The mix is the same: `PERCENT_LIST`, `PERCENT_GET`, `PERCENT_NAME`, `PERCENT_WRITE`.
4. **Stop.** Ends as soon as the app is overloaded: in the last `P99_WINDOW_SECONDS`, the p99 is above `MAX_P99_MS` or more than `MAX_ERROR_PERCENT` of the requests failed.
5. **Report the capacity.** Prints one line per step and the result.
6. **Wait again.** Until the app has finished the requests that were still open, because they belong to the test too. Then prints the dashboard links.

With the default settings it takes at most 11 minutes (1 minute of warm-up and 20 steps of 30 s), plus the seeding, the report and the two waits: at least 15 s each, and up to `CAPACITY_DRAIN_SECONDS` when the app is overloaded. It is shorter when the app reaches its limit earlier.

### Read the result

The output looks like this. **The numbers are invented**, to show the format:

```text
 target/s  requests    sent/s  answered/s  p50 ms  p95 ms  p99 ms  failed %  result
       20       600      20.0        20.0       9      25      48       0.0  ok
       40      1200      40.0        40.0      10      31      70       0.0  ok
       60      1800      60.0        59.8      14      95     240       0.0  ok
       80      2400      80.0        61.5     900    2100    2600       0.0  FAILED: p99 too high, cannot keep up

Whole test: 6000 requests sent to the app, p50 25 ms, p95 1900 ms, p99 2450 ms, 0.0 % failed
Capacity: about 60 requests/s. 80 requests/s was too much.
```

`requests` is the number of requests sent in the step. **Whole test** has the total and the percentiles over all steps. Neither includes the warm-up, or requests that were still open when the test stopped, because JMeter does not record those.

The capacity is the last step before the first one that failed. The real limit is between the two; for a more exact number, run again with a smaller `CAPACITY_STEP_RPS`.

| Result | Meaning |
|---|---|
| `p99 too high` | The p99 of the step is above `MAX_P99_MS` |
| `too many failures` | More than `MAX_ERROR_PERCENT` failed: an error status, or no response within `TIMEOUT_MS` |
| `cannot keep up` | The app answered less than 95 % of the requests sent in this step. The rest is waiting |
| `stopped before the end` | The test ended during this step, so it doesn't count as passed |
| `JMeter sent too little` | JMeter did not reach the target, so the step says nothing about the app. Raise `JMETER_CPUS` or `CAPACITY_MAX_IN_FLIGHT` |

The files are in `results/<time>-capacity`. In addition to [the usual ones](#what-the-test-does), `capacity.txt` has the table above, and `warmup.jtl` and `warmup.log` belong to the warm-up. JMeter's log is called `results.log` here.

Then find out **why** the limit is there: open the dashboard link and go through [Find the bottleneck](#find-the-bottleneck). Change one setting, run the test again, and compare the capacity.

### Only the real test, without the warm-up

`dashboard.txt` has two links to the same dashboard. **Real test** shows only the measurement, in every panel and table; **Warm-up** shows only the warm-up. If you open the dashboard without a link, it shows the last 15 minutes, so usually both.

The graphs shade the warm-up orange and the real test green. Point at the marker below a graph and click **Show only this** to switch. The switches at the top hide the shading. Grafana loses the shading with `docker compose down`; the links keep working.

- **More calls in Grafana than in JMeter's report:** JMeter leaves out requests that were still open when the test stopped, but the app runs them. After an early stop, the difference is about the number of open requests.
- **"Slowest" in the query table** can still show a query of the warm-up, because the app remembers its slowest query for a few minutes.

In the dashboard, **Users** means JMeter threads in this test: roughly, the rounds that are running at that moment. A sudden rise means that requests are piling up.

### Settings

| Setting | Default | Meaning |
|---|---|---|
| `CAPACITY_STEP_RPS` | 20 | Requests per second in the first step, and added in each further step |
| `CAPACITY_MAX_RPS` | 400 | Requests per second in the last step |
| `CAPACITY_STEP_SECONDS` | 30 | Length of each step. Keep it longer than `P99_WINDOW_SECONDS` |
| `CAPACITY_WARMUP_SECONDS` | 60 | Length of the warm-up. 0 = none |
| `CAPACITY_DRAIN_SECONDS` | 600 | Longest wait for leftover requests, after the warm-up and after the test |
| `CAPACITY_MAX_IN_FLIGHT` | 500 | Most rounds running at the same time |
| `MAX_ERROR_PERCENT` | 1 | Most failed requests |
| `MAX_P99_MS` | 800 | Latency limit, shared with the test with users. Must be above 0 here |

All of them take effect with the next `run`. The number of users, the think time and `P99_WARMUP_SECONDS` are not used.

**From capacity to users:** a user with an average pause of 0.5 s sends about 2 requests per second, so 60 requests per second are roughly 30 such users. Real people pause much longer. With one request every 10 s, the same 60 requests per second are about 600 people.

### How the plan works

[products-capacity.jmx](jmeter/products-capacity.jmx) has the same requests as `products-load.jmx`, but an **Arrivals Thread Group** instead of users, and no think time. An *arrival* is one round through the actions. It starts at its planned time, on a free JMeter thread or a new one.

100 rounds send about 120 requests with the default mix, so [capacity.sh](jmeter/capacity.sh) converts: for 60 requests per second it starts 60 x 100 / 120 = 50 rounds per second. [capacity.groovy](jmeter/capacity.groovy) then calculates the table from `results.jtl`.

If you change a request, change it in both `.jmx` files. The search by name is also in `products-by-name.jmx`. The bestsellers are only in `bestsellers.jmx`.

## Search by name

`GET /api/products?name=...` finds products by their exact name, using the index `ix_products_name`. Without it, PostgreSQL would read the whole table for every search. This test measures how many of these searches per second the app can handle:

```bash
docker compose run --rm jmeter by-name
```

It is the [capacity test](#capacity-test) with a plan that sends only this request, [products-by-name.jmx](jmeter/products-by-name.jmx). Settings, stop rule and output are the same; the `PERCENT_` settings are not used. The results are in `results/<time>-by-name`.

A search counts as failed when it doesn't find exactly one product. Otherwise an empty answer would look like a fast success.

### Compare with and without an index

[schema.sql](postgres/schema.sql) creates the index in a new database. A database volume from before the index was added doesn't have it: create it with the command in step 3.

1. Run the test with the index and note the capacity.
2. Drop the index in the running database and run the same test again:

   ```bash
   docker compose exec postgres psql -U eshop -d eshop -c "DROP INDEX ix_products_name"
   ```

3. Create the index again:

   ```bash
   docker compose exec postgres psql -U eshop -d eshop -c "CREATE INDEX IF NOT EXISTS ix_products_name ON products (name)"
   ```

4. Compare `capacity.txt` of both runs. Note yourself which run had the index: `settings.txt` doesn't say.

- **Keep `SEED_PRODUCTS` the same in both runs.** The more products, the more an index gains: without one, the work grows with the table.
- **If the result says "The limit was not reached"**, raise `CAPACITY_MAX_RPS` and repeat both runs.
- **If the app's CPU is at its limit** and not PostgreSQL's, the app hides what the index gains. Give it more `APP_CPUS`, or use more products.
- Run the mixed capacity test both ways too: an index makes every write a little slower.

## How the test plan works

This is the plan of the test with users. For the other one, see [Capacity test](#capacity-test).

[products-load.jmx](jmeter/products-load.jmx) is the script that every simulated user follows. This is its content, as you see it in the JMeter window:

```text
Products load test
|-- Where the app is, and how long to wait     host, port and timeout of all requests
|-- Send JSON                                  Content-Type header of all requests
|-- Users, step by step                        how many users, and when they start
|   |-- Think time before each request         pause of 250 to 750 ms
|   |-- Pick a seeded product                  new random ${product_id} in every round
|   |-- Pick a seeded name                     new random ${product_name} in every round
|   |-- Pick a page                            new random ${page}, 0 to 4, in every round
|   |-- List products                          in 25 % of the rounds
|   |   `-- list products                      GET
|   |-- Read one product                       in 45 % of the rounds
|   |   `-- get product                        GET
|   |-- Find products by name                  in 20 % of the rounds
|   |   `-- get products by name               GET, fails unless exactly one is found
|   `-- Create, update and delete a product    in 10 % of the rounds
|       |-- A new SKU for every product        ${sku} = LOAD-<random UUID>
|       |-- create product                     POST, remembers ${new_id} and ${new_version}
|       `-- Only if it was created
|           |-- update product                 PUT, sends ${new_version} in If-Match
|           `-- delete product                 DELETE
|-- Stop when p99 is too high                  checks the limit after each request
`-- Live results to Grafana                    sends the numbers to the collector
```

A user goes through **Users, step by step** from top to bottom, then starts the next round, until the test ends.

### Example: two steps, 10 and 20 users

The numbers below are from a real run with `START_USERS=10`, `STEP_USERS=10`, `STEP_SECONDS=12` and `MAX_USERS=20`.

**1. Users start in steps.**

| Time | Users | Requests per second |
|---|---|---|
| 0 to 12 s | 10 | about 19 |
| 12 to 24 s | 20 | about 38 |
| 24 s | All stop | |

Twice the users sent twice the requests, so the app kept up. If the requests per second stop growing while users are still added, the app has reached its limit.

**2. Each user works through its rounds.** These are the first requests of one of the users, from before the search by name was added:

| Sent at | Request | Response | Took |
|---|---|---|---|
| 0.0 s | `GET /api/products/0000000000290` | 200 | 55 ms |
| 1.6 s | `POST /api/products` | 201 | 29 ms |
| 2.4 s | `PUT /api/products/0SPDYRJBBC8FY` | 200 | 21 ms |
| 3.1 s | `DELETE /api/products/0SPDYRJBBC8FY` | 204 | 7 ms |
| 3.6 s | `GET /api/products/0000000000633` | 200 | 8 ms |
| 3.9 s | `GET /api/products?page=4&size=20&sort=name,asc` | 200 | 9 ms |

- **Reading:** the seeded products have the IDs `0000000000001` to `0000000001000`, so the plan can pick an existing one without asking the app first.
- **Writing:** the ID `0SPDYRJBBC8FY` came from the response to the `POST`. The plan uses it for the `PUT` and the `DELETE`, so a user changes only the product it created. If the `POST` fails, both are skipped.
- **Version:** the `PUT` must say which version it changes. The plan takes `version` from the same response and sends it as `If-Match: "<version>"`.

**3. The percentages count rounds, not requests.** Each of the four actions is decided separately, so one round can contain several of them, or none. A write is three requests, so 100 rounds send about 25 + 45 + 20 + 3 x 10 = 120 requests, and a quarter of all requests are writes.

**4. Every response is measured.** It goes to `results.jtl` and, summarized, to Grafana. It also counts for the [latency limit](#stop-at-a-latency-limit).

### How a setting reaches the test plan

The plan contains no fixed numbers for the load. For example, `STEP_USERS` travels like this:

```text
.env           STEP_USERS=20
compose.yaml   passes it to the JMeter container
run.sh         -Jstep_users=20
test plan      ${__P(step_users,20)}     the value of step_users, or 20 if it is not set
```

The JMeter window skips the first three, so there the plan uses its own defaults: the same load as in [Settings](#settings), but no latency limit.

## Read the dashboard

Compare every graph with **Users** in the row "Load": which line bends first when users are added? Hover over the **i** of a panel for an explanation.

| Row | Shows |
|---|---|
| Overview | Users, requests per second, p95, failures, CPU of the app and of PostgreSQL |
| Load | Requests per replica, response time inside the app and as users see it |
| API operations and their database queries | Which queries each API operation runs, how often and how long, and how many queries one call needs. See [below](#database-queries-of-an-api-operation) |
| CPU and memory of the containers | App replicas, PostgreSQL, nginx and JMeter, with their limits |
| JVM threads | Live, daemon and peak threads, threads by state |
| JVM memory and garbage collection | Heap, memory pools, memory outside the heap, GC time |
| HikariCP | The settings in use, connections in use and idle, requests waiting for a connection and those that gave up, time to get and to hold a connection, new connections |
| Tomcat | The settings in use, busy request threads, requests waiting for a thread, open connections |
| PostgreSQL | Connections, transactions, rows, most expensive statements, cache hits, locks |

### Database queries of an API operation

Two tables, both for the selected time range:

- **Database queries of each API operation:** one line per query, with a description, the calls, the average, slowest and total time. The query with the largest share is the first one to improve.
- **Database queries per API call:** how many calls ran 0, 1, 2 ... queries.

A search by name usually runs one query, also with `page=0&size=20`. The second one, the count, runs only when the page is full (or empty and not the first), because otherwise the total is already known. To see it, make the page as small as the result: `GET /api/products?name=Product 42&size=1`.

The app measures this itself, in [ApiQueryRecorder](../src/main/java/com/eshop/eshop_app/config/ApiQueryRecorder.java). New endpoints and queries appear by themselves, under their technical name. To give them a readable one, add a value mapping to the columns "API operation" and "What the query does" in the [dashboard](observability/grafana/dashboards/eshop-load-test.json).

### Find the bottleneck

Check from top to bottom and stop at the first match:

| You see | The limit is | Try |
|---|---|---|
| JMeter's CPU near `JMETER_CPUS` | The test itself. The results are not valid | More `JMETER_CPUS`, or longer think times |
| PostgreSQL's CPU at its limit | The database | Look at "Most expensive statements": an index or a cache |
| App CPU at its limit | The app | More `APP_REPLICAS` or `APP_CPUS`. More threads would not help |
| Requests waiting for a database connection, CPUs not full | The connection pool | Shorter transactions first, then a larger `DB_POOL_SIZE` |
| Requests waiting for a Tomcat thread, none waiting for a database connection | The request threads | A higher `TOMCAT_MAX_THREADS` |
| GC above 5 % of the time | Memory | More `APP_MEMORY` |

Change **one** setting at a time and run the same test again.

## Good to know

- **Ignore the first steps after a start.** Java is slow until it has compiled the code that runs often. For numbers you want to compare, run the test twice and use the second run.
- **The numbers are only valid on this computer.** Load generator, app and database share its CPUs. Use them to compare settings, not to predict production.
- **A few products may be left over** after a test, from users that were stopped between create and delete. The next seed removes them.
- **The table is created by [schema.sql](postgres/schema.sql), not by Hibernate**, because several replicas would create it at the same time. If you change `ProductEntity`, `CategoryEntity` or `SaleEntity`, change this file too and recreate the database with `docker compose --profile load down -v`.
- **Only for a local computer.** Grafana has no login, the passwords are fixed, and the collector can read the Docker socket. All ports are bound to `127.0.0.1`.

### Edit the test plan in the JMeter window

Optional. Install JMeter 5.6.3 and, with its Plugins Manager, **Custom Thread Groups**. Then open `jmeter/products-load.jmx`. Without properties it uses the defaults and calls `localhost:18081`. Run real tests from the command line: the window itself uses a lot of CPU.

### Change the dashboard

Edit it in Grafana, then export it as JSON and replace [eshop-load-test.json](observability/grafana/dashboards/eshop-load-test.json). Then run `docker compose restart grafana`. Changes that you don't export are lost when the container is recreated.

## If something goes wrong

| Problem | Solution |
|---|---|
| "port is already allocated" | Change `LB_PORT`, `GRAFANA_PORT` or `PROMETHEUS_PORT` in `.env` |
| App containers do not become healthy | `docker compose logs app`. "Schema validation" means that `schema.sql` and the entities differ, see above |
| App container restarts during the test | Out of memory: raise `APP_MEMORY` |
| Grafana does not open after a test | The containers were removed with `docker compose down`. Run `docker compose up -d --wait`, then open the link in `results/<time>/dashboard.txt`. The data is still there unless you used `down -v` |
| Dashboard is empty | <http://localhost:19091/targets>: every target must be "UP" |
| Only the CPU and memory of the containers are missing | `docker compose logs otel-collector` |
| `service "seed" didn't complete successfully`, or the PostgreSQL graphs are empty | `docker compose logs seed`. "too many clients" means that `POSTGRES_MAX_CONNECTIONS` is too low, see [Settings](#settings) |
| Many failed requests | `docker compose logs lb` shows server errors. In `results.jtl`, the column `responseMessage` has the reason |

## Files

| File | Purpose |
|---|---|
| [.env](.env) | All settings |
| [compose.yaml](compose.yaml) | All containers |
| [../Dockerfile](../Dockerfile) | Image of the app |
| [app/application-loadtest.properties](app/application-loadtest.properties) | Switches on the metrics of the app, on a separate port |
| [nginx/nginx.conf](nginx/nginx.conf) | Load balancer |
| [postgres/](postgres) | Table and seed data |
| [jmeter/](jmeter) | Test plan, start script and image |
| [observability/](observability) | Prometheus, collector, Grafana and the dashboard |
