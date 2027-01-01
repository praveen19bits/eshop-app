# Lesson 4: Two app instances

- **Question:** Where does in-memory fail?
- **Roles and journeys:** Priya opens a product page (J2). Sam changes the product (J3)
- **Time:** about 10 minutes
- **Last updated:** 2027-01-01

> **Already at lesson 6 or later?** The product cache is in Redis now, so you can't see this problem any more. Only reading makes sense here.

In lesson 3, Sam changed a price and Priya saw it at once. That was true because we ran **one** app. Now we run the same app twice, and change no code.

## Why run an app twice?

An **instance** is one running copy of the app. Real shops run several, for two reasons:

- **More visitors:** two instances can answer more requests than one.
- **No outage:** if one stops, the other still works.

A **load balancer** stands in front and sends each request to one of them. Priya sees one shop and doesn't know which instance answers.

## The problem

Both instances use the same database. But an in-memory cache is in the memory of the app, so **each instance has its own**:

```mermaid
flowchart TD
    P["Priya"] --> L["Load balancer"]
    L --> A["Instance A<br/>own cache: 12.99"]
    L --> B["Instance B<br/>own cache: 15.99 (old)"]
    A --> D[("PostgreSQL<br/>12.99")]
    B --> D
```

Think of the note with the phone number again. Now two colleagues each have a note on their desk. Your friend calls **one** of them: "I have a new number". The other one still has the old note.

That is what happens when Sam saves:

1. His request goes to instance A.
2. A writes the new price to the database.
3. A removes **its own** copy. `@CacheEvict` only knows the cache of the app it runs in.
4. B hears nothing, and keeps showing the old price until its copy expires.

## Try it

We leave out the load balancer and open each instance directly. The port tells you which one you are looking at: **8080 is A, 8082 is B**.

**1. Start A**, if it isn't running: `.\mvnw.cmd spring-boot:run`

**2. Start B** in a second PowerShell window, in the project folder:

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=8082"
```

**3. Get ready to change the price.** As Sam, open <http://localhost:8080/manage> and go to the price form of the wall clock. Type a new price, but **don't save yet**.

**4. Watch both instances.** Paste this into a third PowerShell window:

```powershell
$id = (Invoke-RestMethod 'http://localhost:8080/api/products?name=Wall clock').data[0].id
1..15 | ForEach-Object {
    $a = (Invoke-RestMethod "http://localhost:8080/api/products/$id").price
    $b = (Invoke-RestMethod "http://localhost:8082/api/products/$id").price
    "$(Get-Date -Format HH:mm:ss)  A (8080): $a   B (8082): $b"
    Start-Sleep 5
}
```

**5. Save the price** as soon as the first line appears. Then watch the two columns.

**6. Stop B first** when you are done, with `Ctrl+C` in its window. If A started the database, stopping A also stops the database.

## What you should see

```text
15:47:28  A (8080): 15.99   B (8082): 15.99
15:47:33  A (8080): 12.99   B (8082): 15.99     <- saved on A, B doesn't know
...
15:48:23  A (8080): 12.99   B (8082): 15.99     <- still the old copy
15:48:28  A (8080): 12.99   B (8082): 12.99     <- expired, read again
```

Your prices will differ. A is right at once. B is wrong until its copy expires. If B already had a copy before you started the script, that happens sooner.

We also deleted a product on A, and counted how often each instance had to ask the database:

| What we did | Instance A | Instance B |
|---|---|---|
| Changed a price on A | New price at once | Old price for up to **60 seconds** |
| Deleted a product on A | "This product doesn't exist" | Page still opened for up to **60 seconds** |
| Opened the same 2 products on both | 2 misses | **2 misses again** |

The last row is a second, smaller weakness: B can't use what A has already read. With 10 instances, the database is asked up to 10 times for the same product.

**With a load balancer it looks even stranger.** Priya's reloads can go to A, then B, then A. She sees 12.99, then 15.99, then 12.99 again.

## Can we fix it and stay in memory?

| Idea | Why it is not enough |
|---|---|
| Shorter expiry, for example 5 seconds | The price is wrong for a shorter time, but still wrong. And there are more misses |
| Always send Priya to the same instance | Her price no longer jumps back and forth, but it can still be old |
| A tells all the others to evict | It works, but we must build and run the messages. And what if one gets lost? |
| **One cache that all instances share** | One copy, so one eviction is enough. It needs another server |

The last idea is what Redis is for.

**In-memory is not wrong, though.** The category menu almost never changes, and nobody is hurt if a new category shows up a minute later. It can stay in memory, even with 10 instances.

## Check your understanding

The wall clock costs 15.99, and A and B each have a copy. At 10:00 Sam changes the price to 12.99 on A:

| Time | Database | A's copy | B's copy |
|---|---|---|---|
| 09:59 | 15.99 | 15.99 | 15.99 |
| 10:00, Sam saves on A | **12.99** | removed (eviction) | 15.99, **old** |

1. Imagine that B had **no** copy of the clock at 10:00. Which price does Priya see on B?
2. Imagine that we delete `expireAfterWrite=60s` from the settings, so copies have no time limit. How long could B show 15.99?
3. Now the 60 seconds are back. What makes B show the right price in the end: eviction or expiry?

<details>
<summary>Answers</summary>

**1. The new price, 12.99.** It is a miss, so B asks the database.

**2. There is no time limit, so it could be days.** B has a copy, so it never asks the database:

| Time | Priya opens the clock on B | Why |
|---|---|---|
| 10:01 | 15.99 | B has a copy |
| 18:00 | 15.99 | Same copy |
| Next week | 15.99 | Still the same copy |

It ends only if something else removes the copy:

- B restarts, which empties its memory.
- Someone changes the clock **on B**, so B evicts its own copy.
- B's cache is full (1,000 entries) and drops the clock to make room.

**3. Expiry.** Eviction only worked on A. Say B stored its copy at 09:59:30:

| Time | B shows | Why |
|---|---|---|
| 10:00:00 | 15.99 | Sam saves on A. B doesn't know |
| 10:00:20 | 15.99 | The copy is 50 seconds old, still allowed |
| 10:00:30 | **12.99** | The copy is 60 seconds old, so B drops it and asks the database |

This is why lesson 3 called expiry the **safety net**: eviction is the normal way to remove an old copy, and expiry catches the cases that eviction misses.

With the phone number notes: your friend calls only you, so you throw your note away. That is eviction. Your colleague gets no call, but throws every note away after a day and looks the number up again. That is expiry.

</details>

**Next:** in [lesson 5](05-meet-redis.md) we meet Redis, the shared cache. We first use it by hand, without Java.
