# Lesson 5: Meet Redis

- **Question:** What is Redis?
- **Roles and journeys:** we replay lesson 4: Priya opens a product page (J2), Sam changes the product (J3)
- **Time:** about 10 minutes
- **Last updated:** 2027-01-01

In lesson 4, instance B kept showing an old price, because each instance had its own cache. Now we meet a cache that both can share. We don't touch the app: you type the commands that the app will send in lesson 6.

## The idea

**Redis is a separate program that keeps data in memory, and answers requests over the network.** Many apps can use it at the same time.

```mermaid
flowchart TD
    A["Instance A"] --> R["Redis<br/>one copy: 12.99"]
    B["Instance B"] --> R
    A --> D[("PostgreSQL<br/>12.99")]
    B --> D
```

With the phone number notes: until now, each colleague had a note on their own desk. Redis is **one whiteboard in the hallway**. If you wipe the number off, it is gone for everybody. But you have to get up and walk to the whiteboard.

## How Redis stores data

Like our cache from lesson 3: a **key**, and the **value** that belongs to it.

| Key | Value | Time left |
|---|---|---|
| `product:P1` | 24.99 | 40 seconds |
| `product:P2` | 15.99 | 12 seconds |

`product:P2` is only a name that we chose. The part before the colon says what kind of thing it is, so that product 2 and category 2 don't get the same key.

To keep it simple, we store only the price. In lesson 6 the value is the whole product, as text.

## Four commands are enough

| Command | Meaning | In lesson 3 this was |
|---|---|---|
| `GET product:P2` | Give me the copy | Looking in the cache: a hit or a miss |
| `SET product:P2 15.99 EX 60` | Keep this copy for 60 seconds | Storing after a miss, with `expireAfterWrite=60s` |
| `DEL product:P2` | Remove the copy | `@CacheEvict` |
| `TTL product:P2` | How many seconds are left? | We couldn't see this |

`EX` means "expire after this many seconds".

## Try it

You need Docker Desktop, but not the app.

**1. Start Redis** in a PowerShell window:

```powershell
docker run -d --rm --name redis-lesson redis:8-alpine
```

**2. Open two windows side by side.** The first one plays instance A, the second one plays instance B. Run this in **both**:

```powershell
docker exec -it redis-lesson redis-cli
```

The prompt changes to `127.0.0.1:6379>`. Now you are talking to Redis.

**3. Replay lesson 4.** Type each command in the window of that instance:

| Step | Window | Type | Redis answers | What it means |
|---|---|---|---|---|
| 1 | A | `GET product:P2` | `(nil)` | **Miss.** A would now ask PostgreSQL |
| 2 | A | `SET product:P2 15.99 EX 600` | `OK` | A keeps a copy |
| 3 | **B** | `GET product:P2` | `"15.99"` | **Hit**, although B never stored it |
| 4 | A | `DEL product:P2` | `(integer) 1` | Sam saved a new price on A, so A evicts |
| 5 | **B** | `GET product:P2` | `(nil)` | **B's copy is gone too** |

Step 5 is the whole lesson. In lesson 4, B was wrong for up to 60 seconds. Now B gets a miss, asks the database and has the new price.

We used 600 seconds only to give you time to type.

**4. Watch a copy expire.** In either window:

```text
SET product:P2 12.99 EX 20
TTL product:P2
```

Repeat `TTL product:P2` a few times (the arrow-up key brings it back). The number goes down. After 20 seconds, `GET product:P2` answers `(nil)`.

**5. Forget the expiry.** Type `SET product:P2 12.99` without `EX`, then `TTL product:P2`.

| `TTL` answers | Meaning |
|---|---|
| `13` | 13 seconds left |
| `-1` | The key exists, but **never expires** |
| `-2` | There is no such key |

You get `-1`. Redis doesn't add an expiry for you, so the safety net from lesson 3 is missing.

**6. Clean up.** Type `exit` in both windows, then:

```powershell
docker stop redis-lesson
```

This also removes the container and its data.

## Why is Redis fast?

- **The data is in memory.** Redis doesn't have to read a disk to answer.
- **It goes straight to the key.** Redis calculates from the key where the value is, like a cloakroom ticket with the number of the hook. It doesn't search. This is called a **hash table**.
- **It runs one command at a time.** Each one is tiny, so no command has to wait for a lock held by another.

We checked the second point, with one client sending one `GET` after the other:

| Keys in Redis | Average time per `GET` |
|---|---|
| 3 | 0.045 ms |
| 1,000,000 | 0.046 ms |

A million keys, and practically the same time. This was measured inside the Redis container; from another computer, the trip over the network is added to both.

The last point has a downside: one slow command makes everybody wait. `KEYS *`, which lists every key, is the famous example. Never use it on a real system.

## Redis is not faster than in-memory

This surprises many people. Compare where the copy is:

| | In-memory (Caffeine) | Redis |
|---|---|---|
| Where is the copy? | In the app itself | In another program, over the network |
| One eviction reaches all instances | No | **Yes** |
| Copy survives a restart of the app | No | **Yes** |
| Speed of a hit | **Fastest**, no network | Fast, but each hit is a trip over the network |
| One more server to run, which can fail | **No** | Yes |

We don't take Redis because it is faster. We take it because it is **shared**.

And Redis is not magic: it knows nothing about PostgreSQL. If the price changes and nobody sends `DEL`, Redis keeps the old price, just like Caffeine.

## Check your understanding

It is 10:00. Redis holds the wall clock, and A and B both use Redis:

| Key | Value | `TTL` |
|---|---|---|
| `product:P2` | 15.99 | 40 |

1. At 10:00 Sam changes the price to 12.99 on A, and A sends `DEL product:P2`. At 10:01 Priya opens the clock on B. Is it a hit or a miss, and which price does she see?
2. Instead, somebody changes the price directly in the database at 10:00, and nobody sends `DEL`. Until when can Priya see 15.99?
3. Same as question 2, but `TTL` had answered `-1`. Until when now?

<details>
<summary>Answers</summary>

**1. A miss, and she sees 12.99.** There was only one copy, and A removed it. B asks the database and stores the new price in Redis.

**2. Until 40 seconds after 10:00.** Then the copy expires, and the next request is a miss:

| Time | `GET product:P2` | Priya sees |
|---|---|---|
| 10:00:10 | `"15.99"` | 15.99, old |
| 10:00:39 | `"15.99"` | 15.99, old |
| 10:00:41 | `(nil)`, a miss | **12.99**, from the database |

**3. There is no time limit.** `-1` means that the copy never expires. Both instances show the old price until somebody removes or replaces the copy. Restarting A or B doesn't help any more, because the copy isn't in their memory.

</details>

**Next:** in [lesson 6](06-redis-in-the-app.md) the app sends these commands itself. We move the product cache to Redis and repeat the test with two instances.
