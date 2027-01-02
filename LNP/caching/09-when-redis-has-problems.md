# Lesson 9: When Redis has problems

- **Question:** What if Redis is down or full?
- **Roles and journeys:** Priya opens a product and the bestsellers (J2, J4), Sam changes a price (J3), and Alex keeps the shop running (J5)
- **Time:** about 20 minutes
- **Last updated:** 2027-01-02

Everything in Redis is only a **copy**. The real products are in PostgreSQL. So if Redis has a problem, the shop should get slower, but it should never stop.

In lesson 6 it did stop: without Redis, the product page showed error 500.

## Three problems

Think of the whiteboard from lesson 5, where a colleague reads out numbers for you.

| Problem | In the office | In the shop |
|---|---|---|
| **Redis is down** | The colleague has gone home | Nobody answers |
| **Redis is frozen** | The colleague sits there, but doesn't answer | The app waits and waits |
| **Redis is full** | There is no room on the whiteboard | New copies can't be written |

What would you do in the office? Wait a moment, and then look into the real files. That is what the app has to learn.

## Three answers

### 1. Don't wait long: a timeout

A **timeout** is the longest time that the app waits for an answer. The default for Redis is **60 seconds**. We froze Redis and opened the wall clock with the code of lesson 8:

| Time | What happens |
|---|---|
| 0 s | Priya opens the wall clock. The app asks Redis |
| 1 to 59 s | The app waits. Priya sees an empty page |
| 60 s | The app gives up: **error 500** |

Now we wait for half a second. Redis normally answers in about a millisecond, so half a second already means that something is wrong. In [application.properties](../../src/main/resources/application.properties):

```properties
spring.data.redis.timeout=${REDIS_TIMEOUT_MS:500}ms
spring.data.redis.connect-timeout=${REDIS_CONNECT_TIMEOUT_MS:500}ms
```

The first is for an answer, the second for making the connection. `${REDIS_TIMEOUT_MS:500}` means: use the variable `REDIS_TIMEOUT_MS` if there is one, otherwise 500.

### 2. Go on without the cache: an error handler

A timeout alone only gives Priya the error sooner. The app also has to know what to do next. In [CacheConfig](../../src/main/java/com/eshop/eshop_app/config/CacheConfig.java):

```java
public class CacheConfig implements CachingConfigurer {

    @Override
    public CacheErrorHandler errorHandler() {
        return new LoggingCacheErrorHandler();
    }
```

Spring calls this handler when a cache fails. This one writes a warning to the log, and Spring goes on:

| What failed | What happens now |
|---|---|
| Reading a copy | It counts as a **miss**, so the app asks PostgreSQL |
| Storing a copy | Nothing is stored. Priya still gets her page |
| Removing a copy, after Sam changed a price | The price is saved in PostgreSQL, but **the old copy may stay**. More about that below |

### 3. Make room: an eviction policy

By default, Redis has no memory limit of its own. And if you set one, it does **not** remove old entries when it is full. It refuses new ones.

The **eviction policy** tells Redis what to remove. In [compose.yaml](../../compose.yaml):

```yaml
command: ["redis-server", "--maxmemory", "64mb", "--maxmemory-policy", "allkeys-lru"]
```

| Part | Meaning |
|---|---|
| `--maxmemory 64mb` | Use at most 64 MB for data |
| `allkeys` | Any entry may be removed |
| `lru` | "Least recently used": remove what nobody has used for the longest time |

An example with room for only 3 products:

| Step | What happens | In Redis, last used first |
|---|---|---|
| 1 | Priya opened the headphones, then the lamp, then the clock | Clock, lamp, headphones |
| 2 | Ben opens the headphones: a hit | **Headphones**, clock, lamp |
| 3 | Carla opens a mug: a miss. There is no room, so Redis removes the **lamp** | **Mug**, headphones, clock |
| 4 | Dev opens the lamp: a miss, and PostgreSQL has it | **Lamp**, mug, headphones |

Removing an entry is never a disaster, because it is only a copy. Popular products stay.

(To save time, Redis compares only a few random entries, so it removes an old one, but not always the very oldest.)

## Try it

**1. Restart with the new settings.** Stop your apps with `Ctrl+C`, then:

```powershell
cd C:\dev-work\eshop-app
docker compose up -d --wait
.\mvnw.cmd spring-boot:run
```

**2. Prepare a second PowerShell window:**

```powershell
cd C:\dev-work\eshop-app
$id = (Invoke-RestMethod 'http://localhost:8080/api/products?name=Wall clock').data[0].id
$url = "http://localhost:8080/api/products/$id"
function Show-Price {
    $time = Measure-Command { $script:price = (Invoke-RestMethod $url).price }
    "{0}  {1}  after {2:N2} s" -f (Get-Date -Format HH:mm:ss), $script:price, $time.TotalSeconds
}
Show-Price
Show-Price
```

`Show-Price` opens the product, and prints the price and how long it took.

**3. Turn Redis off:**

```powershell
docker compose stop redis
Show-Price
Show-Price
docker compose start redis
```

While it is off, you can also click through <http://localhost:8080/shop>. Look at the log of the app, too.

**4. Change a price while Redis is off.** As Sam, open the price form of the wall clock on <http://localhost:8080/manage>, and type a new price, but don't save yet. Then paste this, and do what it says. Be quick, because the copy only lives for 60 seconds:

```powershell
function Test-OldPrice {
    Show-Price
    docker compose stop redis
    Read-Host "Save the new price in the browser, then press Enter here"
    Show-Price
    docker compose start redis
    1..20 | ForEach-Object { Show-Price; Start-Sleep 3 }
}
Test-OldPrice
```

**5. Make Redis full**, first with the behaviour that Redis has by default:

```powershell
docker compose exec redis redis-cli FLUSHALL
docker compose exec redis redis-cli CONFIG SET maxmemory-policy noeviction
docker compose exec redis redis-cli CONFIG SET maxmemory 1mb
docker compose exec redis redis-cli SET hello world
Show-Price
```

`FLUSHALL` removes everything from Redis. We may do that because there are only copies in it. 1 MB is less than Redis needs for itself, so it is full at once.

**6. Now with our policy.** The second command is a test tool that comes with Redis. It writes 100,000 entries of 1,000 bytes, which is more than fits into 64 MB:

```powershell
docker compose restart redis
docker compose exec redis redis-benchmark -q -t set -n 100000 -r 1000000 -d 1000
docker compose exec redis redis-cli SET hello world
docker compose exec redis redis-cli INFO stats | Select-String evicted_keys
docker compose exec redis redis-cli FLUSHALL
```

The restart brings back the settings of `compose.yaml`, because `CONFIG SET` is only for now.

## What you should see

**Step 3:** the page works without Redis, but it takes a second:

```text
12:11:48  15.99  after 0.04 s
12:11:49  15.99  after 0.02 s
12:11:51  15.99  after 1.02 s     <- Redis is off
12:11:52  15.99  after 1.02 s
```

Why 1 second, if the timeout is half a second? The app asks Redis **twice**: "Do you have it?" and, after PostgreSQL has answered, "Please store it". You find both in the log:

```text
WARN ... Cache 'products' failed to get entry with key 'ProductId[value=...]'
WARN ... Cache 'products' failed to put entry with key 'ProductId[value=...]'
```

We measured the same with a **frozen** Redis (`docker compose pause redis`):

| Redis is frozen | Lesson 8 | Lesson 9 |
|---|---|---|
| Product page | **Error 500 after 60 s** | Works, 1.0 s |
| Bestsellers | (not measured) | Works, 0.6 s |
| Product list, which isn't cached | (not measured) | Works, 0.02 s |

**Step 4:** the surprise. Sam changes the price from 15.99 to 12.99. (The times are from our run, which started with another price.)

```text
12:12:01  15.99  after 0.01 s     <- the copy is stored
12:12:08  12.99  after 1.02 s     <- Redis is off: the new price, from PostgreSQL
12:12:10  12.99  after 1.02 s
12:12:13  15.99  after 0.01 s     <- Redis is back, and so is the OLD price
   ...
12:12:46  15.99  after 0.01 s
12:12:49  12.99  after 0.02 s     <- the copy has expired
```

| Time | PostgreSQL | The copy in Redis |
|---|---|---|
| 12:12:01 | 15.99 | 15.99, expires after 60 s |
| Redis off, Sam saves | **12.99** | Still 15.99. The app says "remove it", but nobody hears it |
| Redis on again | 12.99 | 15.99, because Redis saved its data when it stopped |
| About 12:12:48 | 12.99 | Expired |

**The expiry is the safety net again**, as in lessons 3 and 4. Without it, the old price would stay until the next change. If you didn't see the old price, more than 60 seconds had passed.

**Step 5:** full, and nothing may be removed:

```text
OOM command not allowed when used memory > 'maxmemory'.
```

OOM means "out of memory". The page still works, but the app can't store anything new. We opened the bestsellers 5 times, and the expensive query ran **5 times**. The cache is there, but useless.

**Step 6:** `SET hello world` answers `OK`, and `evicted_keys` shows how many entries Redis has removed to make room (ours: 36,132). Again we opened the bestsellers 5 times: **1 query**.

## What is still a risk

**1. All the work goes to PostgreSQL.** Without Redis there is no cache, and no lock against the stampede from lesson 8. In the load test of lesson 7, the bestsellers without a cache worked with 1 to 2 requests per second, and failed with 5 to 6. So with many sales and many visitors, the shop can still break while Redis is down. Alex must notice the warnings quickly.

**2. Every page waits.** One second for each product is fine for a short problem. There are ways to avoid it, which we don't need yet:

| Way | How | The price |
|---|---|---|
| Fail at once when there is no connection | One more setting of the Redis client | Doesn't help when Redis is frozen |
| A "circuit breaker" | After a few failures, the app doesn't ask Redis at all for a while | Another library and more settings |
| A second Redis that takes over | The first one fails, the second goes on | More to run and to pay for |

**3. The health page can mislead.** Without Redis, `/actuator/health` says `DOWN`, although the shop works. If something uses that address to decide whether an instance gets visitors, it would turn off **all** of them. Our load test setup asks `/actuator/health/readiness` instead, which stays `UP`.

## Check your understanding

The lamp costs 24.99, and its copy was stored in Redis at 10:00:00 with 60 seconds to live. At 10:00:10, Redis stops. At 10:00:20, Sam changes the price to 19.99. At 10:00:30, Redis is back, and the app is connected again.

1. Priya opens the lamp at 10:00:25. Which price does she see, and about how long does she wait?
2. Ben opens it at 10:00:40, and Carla at 10:01:10. Which prices do they see?
3. Redis is full and removes the copy of the lamp. Is the lamp lost? What does the next visitor notice?

<details>
<summary>Answers</summary>

**1. 19.99, after about 1 second.** Redis is off, so the app waits half a second, asks PostgreSQL, tries to store the copy, and waits half a second again.

**2. Ben sees 24.99, Carla 19.99.**

| Time | What happens | Price |
|---|---|---|
| 10:00:20 | Sam saves. The copy can't be removed | |
| 10:00:30 | Redis is back, with the old copy | |
| 10:00:40 | Ben: a hit, with the **old** copy | 24.99 |
| 10:01:00 | The copy expires | |
| 10:01:10 | Carla: a miss, so PostgreSQL answers | 19.99 |

**3. No.** The lamp is in PostgreSQL. The next visitor has a miss, which takes a few milliseconds longer, and then the copy is there again.

</details>

**Next:** we have used memory, Redis, and no cache at all. How do you choose? That is [lesson 10](10-decide.md).
