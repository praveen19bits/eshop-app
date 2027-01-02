# Lesson 8: Stampede

- **Question:** What if 1,000 users miss together?
- **Roles and journeys:** Many visitors like Priya open the bestsellers in "Home" at the same moment (J4). Alex protects the database (J5)
- **Time:** about 20 minutes
- **Last updated:** 2027-01-01

In lesson 7 we said: with the cache, the query runs **once** in 5 minutes. That was too simple. Now we look at the moment when the list expires.

## The problem

The query takes half a second. Say the list expires at 10:05:00.0, and somebody opens the page every tenth of a second:

| Time | Who | Is the list in Redis? | So |
|---|---|---|---|
| 10:05:00.0 | Priya | No | Starts the query |
| 10:05:00.1 | Ben | No, Priya's query still runs | Starts **the same query** |
| 10:05:00.2 | Carla | No | Starts **the same query** |
| 10:05:00.3 | Dev | No | Starts **the same query** |
| 10:05:00.5 | | Priya's query is done, the list is stored | |
| 10:05:00.6 | Eve | **Yes** | Gets the list |

One query was needed, but the database got several. With 1,000 visitors at the same time it gets up to 1,000, and they slow each other down. This is a **cache stampede**: everybody runs to the database at once, like a herd.

Think of an empty coffee pot in the office. Ten people see it, and all ten start to make coffee.

## The idea: a lock

The first person puts a note on the machine: "I'm making coffee". The others read it, wait, and then take a cup from the same pot.

In software, that note is a **lock**:

| Time | Who | What happens |
|---|---|---|
| 10:05:00.0 | Priya | No list. Gets the lock, and starts the query |
| 10:05:00.1 | Ben | There is a lock, so he waits |
| 10:05:00.2 | Carla | There is a lock, so she waits |
| 10:05:00.5 | Priya | Stores the list and removes the lock |
| a moment later | Ben, Carla | No lock any more. They look again and **find the list** |

**One query instead of many.** Ben and Carla don't lose much, because their own query would have taken just as long.

### Why is the lock in Redis?

We can run several app instances. A lock in the memory of instance A is invisible to B, just like the cache in lesson 4. Redis is the place that all of them see.

The lock is a normal key, created with one command:

```text
SET bestsellers~lock me NX PX 10000
```

| Part | Meaning |
|---|---|
| `bestsellers~lock` | The name of the lock |
| `me` | The value. It doesn't matter here |
| `NX` | Only if the key does **not** exist. So only one can win, even if two try at the same moment |
| `PX 10000` | Redis removes it after 10,000 ms, which is 10 seconds |

**Why 10 seconds?** Normally, the winner removes the lock. But imagine that its app crashes in the middle of the query. Without a time limit, the lock would stay forever, and so would the waiting. It is the safety net again, as in lesson 3.

## What is new in the code

Spring can do all of this. It needs **two** settings, and they only work together.

**1. Ask for it**, in [BestsellerService](../../src/main/java/com/eshop/eshop_app/service/BestsellerService.java):

```java
@Cacheable(cacheNames = CacheConfig.BESTSELLERS, sync = true)
```

`sync = true` means: if several requests miss the same key, run the method only once.

**2. Turn the lock on**, in [CacheConfig](../../src/main/java/com/eshop/eshop_app/config/CacheConfig.java), only for the cache `bestsellers`:

```java
locking.enable((lock) -> lock.sleepTime(LOCK_CHECK_INTERVAL)      // look again every 10 ms
    .lockTimeout(TtlFunction.just(LOCK_TIMEOUT)))                 // gone after 10 s at the latest
```

> **A trap:** `sync = true` alone does nothing with Redis. There is no error and no warning. You only notice it if you count the queries. Also, without `lockTimeout`, Spring's lock has **no** time limit.

**One thing we gave up:** `unless` can't be combined with `sync`. So an empty list is now remembered too. If a new category gets its first sale, it can take up to 5 minutes to show. For bestsellers, that is fine.

**Why not for products?** Reading a product takes about a millisecond. Even many of these queries at once are no problem, and a lock costs extra commands for every read.

## Try it

**1. Stop your apps** with `Ctrl+C`. First we want to see the problem, so remove `, sync = true` in `BestsellerService` and save the file:

```java
@Cacheable(cacheNames = CacheConfig.BESTSELLERS)
```

**2. Start one app**, in the project folder:

```powershell
cd C:\dev-work\eshop-app
docker compose up -d --wait
.\mvnw.cmd spring-boot:run
```

**3. Add a million sales**, in a second PowerShell window. If you still have them from lesson 7, skip this step. An error about a "duplicate key" also means that they are there:

```powershell
cd C:\dev-work\eshop-app
docker compose exec postgres psql -U eshop -d eshop -c "insert into sales (id, product_id, quantity, sold_at) select 'TEST' || lpad(n::text, 9, '0'), p.id, 1 + n % 5, now() from generate_series(1, 1000000) n join products p on p.sku = 'EXAMPLE-P' || (1 + n % 3)"
```

**4. Send 100 visitors at once.** Paste this into the second window:

```powershell
$home1 = ((Invoke-RestMethod 'http://localhost:8080/api/categories').data | Where-Object name -eq 'Home').id
$url = "http://localhost:8080/api/categories/$home1/bestsellers"
function Remove-List { docker compose exec redis redis-cli DEL "bestsellers::$home1" | Out-Null }
function Get-Queries { [int](Invoke-RestMethod 'http://localhost:8080/actuator/metrics/spring.data.repository.invocations?tag=method:findBestsellers').measurements[0].value }
function Start-Stampede {
    Remove-List
    Invoke-RestMethod $url | Out-Null
    $before = Get-Queries
    Remove-List
    $time = Measure-Command { curl.exe -s -Z --parallel-immediate --parallel-max 100 -o NUL "${url}?visitor=[1-100]" }
    "{0} queries, everybody served after {1:N1} s" -f ((Get-Queries) - $before), $time.TotalSeconds
}
Start-Stampede
Start-Stampede
```

What it does:

| Part | Meaning |
|---|---|
| `Remove-List` | Deletes the list from Redis, as if it had just expired |
| `Get-Queries` | Asks the app how often the expensive query has run since it started |
| `curl.exe ... [1-100]` | Opens the address 100 times at once. `?visitor=1` to `?visitor=100` only makes it count, and the app ignores it |
| `Start-Stampede` | Counts the queries before and after, and shows the difference |

**5. Now with the lock.** Stop the app, put `, sync = true` back, save, and start the app again. Then, in the second window:

```powershell
Start-Stampede
Start-Stampede
```

**6. Be the lock yourself.** Paste all four lines at once:

```powershell
docker compose exec redis redis-cli SET "bestsellers~lock" me NX PX 10000
docker compose exec redis redis-cli SET "bestsellers~lock" you NX PX 10000
"{0:N1} s" -f (Measure-Command { Invoke-RestMethod $url }).TotalSeconds
"{0:N1} s" -f (Measure-Command { Invoke-RestMethod $url }).TotalSeconds
```

This is what happens when an app crashes while it holds the lock.

**7. Remove the million again** when you are done:

```powershell
docker compose exec postgres psql -U eshop -d eshop -c "delete from sales where id like 'TEST%'"
```

## What you should see

Your times will differ, but not the number of queries:

```text
100 queries, everybody served after 3.4 s     <- step 4, without the lock
100 queries, everybody served after 3.3 s
1 queries, everybody served after 0.8 s       <- step 5, with the lock
1 queries, everybody served after 0.6 s
```

And step 6:

```text
OK            <- "me" got the lock
              <- "you" got nothing, because it is taken
9.6 s         <- the page waited until Redis removed the lock
0.1 s         <- back to normal
```

We also sent 50 visitors to each of **two** app instances at the same time, three times for each version:

| Version | Queries for 100 visitors | Half of them waited less than | The slowest waited |
|---|---|---|---|
| No `sync`, no lock | **100** | 2.4 to 2.6 s | 3.3 to 3.4 s |
| Only `sync = true` | **100** | 2.3 to 2.4 s | 3.1 to 3.4 s |
| `sync = true` and the lock | **1** | 0.3 to 1.1 s | 0.5 to 1.5 s |

- **The second row is the trap:** exactly as bad as doing nothing.
- **With the lock it is one query, for both instances together.**

## Why does the last visitor wait longer?

The list is there after about 0.3 seconds. But the last of 100 visitors gets it later, because the others wait for the **lock**, not for the database:

1. The query is done, and the list is in Redis.
2. Everybody who waited now tries to take the lock, only to look whether the list is there.
3. One gets it. The others sleep and try again.

In the office: the coffee is ready, but everybody must hold the note for a moment before taking a cup.

So the sleep matters. In the worst case, only one visitor gets through per sleep:

| Sleep | Worst case for 100 visitors |
|---|---|
| 50 ms (Spring's default) | 100 x 50 ms = 5 s, plus the query |
| 10 ms (ours) | 100 x 10 ms = 1 s, plus the query |

We started with 50 ms. On one computer, the last visitor then waited 5.6 and 6.2 seconds, which is **longer than without a lock**. So we compared both on one app instance, with 10 stampedes each:

| Sleep | Queries | The last of 100 visitors waited | Commands for Redis per stampede |
|---|---|---|---|
| 50 ms | 1 | 0.9 to 1.8 s | About 860 to 1,520 |
| 10 ms | 1 | **0.5 to 1.2 s** | About 1,520 to 3,400 |

10 ms costs more commands, but Redis can easily handle a few thousand.

**A lock protects the database. It doesn't promise that every visitor is faster.**

## What the lock costs

- **Somebody always waits.** The visitors at 10:05 wait for the query.
- **It locks the whole cache, not one category.** While the list of "Home" is being made, visitors of "Electronics" wait too, even if their list is there. You saw that in step 6: the list was there, and the page still had to wait. With a few categories and one short query in 5 minutes, we accept that.

There are other ways, which we don't need here:

| Way | How | The price |
|---|---|---|
| Show the old list | Everybody gets the old list while one request makes the new one | Nobody waits, but the list is older, and it is more code |
| Renew before it expires | A job makes the list every 4 minutes | Also works for lists that nobody looks at |
| Different expiry times | 5 minutes plus a few random seconds | Helps when **many different** entries expire together, not when many people want the same one |

## Check your understanding

The query takes half a second. The list of "Home" has just expired, and 200 visitors come at the same moment: 100 on instance A and 100 on instance B.

1. How often does the query run (a) without a lock, (b) with a lock in the memory of each instance, (c) with the lock in Redis?
2. Priya's request on A has the lock. After 0.2 seconds, A crashes. What happens to the visitors on B?
3. Imagine that the lock had a time limit of 0.1 seconds instead of 10. What goes wrong?

<details>
<summary>Answers</summary>

**1. (a) 200 times, (b) 2 times, (c) once.** In (b), A and B each have their own lock and don't see the other one. For us, 2 would also be fine. With 20 instances it would be 20.

**2. They wait for up to 10 seconds, and then it works again.**

| Time | What happens |
|---|---|
| 0.0 s | A gets the lock, with a limit of 10 s |
| 0.2 s | A crashes. Nobody removes the lock |
| 0.2 to 10 s | B's visitors wait |
| 10 s | Redis removes the lock. One request on B gets it and runs the query |
| 10.5 s | The list is there, for everybody |

**3. The lock disappears while the query still runs, so others start it too.**

| Time | What happens |
|---|---|
| 0.0 s | Priya gets the lock and starts the query, which needs 0.5 s |
| 0.1 s | The lock is gone, but there is no list yet |
| just after | Ben gets the lock and starts **the same query** |
| 0.2 s | Gone again, and Carla starts it too |

So the time limit must be longer than the slowest query. But if it is too long, a crash blocks the page for too long. 10 seconds is 20 times our query.

</details>

**Next:** now even our lock depends on Redis. What if Redis is down, or full? That is [lesson 9](09-when-redis-has-problems.md).
