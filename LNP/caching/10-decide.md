# Lesson 10: Decide

- **Question:** In-memory, Redis, both or none?
- **Roles and journeys:** You are the developer now. You decide for Priya (J1, J2, J4), Sam (J3) and Alex (J5)
- **Time:** about 25 minutes
- **Last updated:** 2027-01-02

This lesson changes no code. It puts our measurements side by side, so that you can decide for yourself next time.

## How fast is each place?

We read the **same product** 5,000 times from each place, one after the other, and repeated that four times. This is the time inside the app, without the browser:

| Where the app reads it | Half of the reads took less than | In one second, one after the other |
|---|---|---|
| PostgreSQL | 1.7 to 2.3 ms | About 500 |
| Redis | 0.9 to 1.2 ms | About 1,000 |
| Memory of the app | **Less than 0.001 ms** | More than a million |

Everything ran on one computer. Your numbers will differ.

In the office: memory is a note on your desk, Redis is the whiteboard down the hall, and PostgreSQL is the archive.

**Redis is only about twice as fast as PostgreSQL here.** That surprises many people. Finding a product by its id is easy for PostgreSQL, and both have to be asked over the network. Now compare the bestsellers with a million sales:

| | From PostgreSQL | From Redis | Saved per visit |
|---|---|---|---|
| One product | About 2 ms | About 1 ms | **1 ms** |
| Bestsellers | 200 to 500 ms | A few ms | **Hundreds of ms** |

So Redis isn't what makes a page fast. **Not repeating expensive work** makes it fast.

## The four choices

| Choice | Good | Bad | Seen in |
|---|---|---|---|
| **No cache** | Always right, nothing to run or explain | Every visit asks the database | Lesson 1 |
| **In memory** | The fastest, and no extra server | Each instance has its own copy, and they can disagree. Empty after a restart | Lessons 2 to 4 |
| **Redis** | One copy for all instances, so one eviction is enough | Another server that can fail, and every read uses the network | Lessons 5 to 9 |
| **Both** | See below | See below | |

"Both" can mean two different things:

**1. Side by side: each kind of data has its own place.** This is what our shop does. The menu is in memory, products and bestsellers are in Redis. It's simple, because each entry has only one place.

**2. One behind the other: the same data in both.** The app looks into its memory first, then into Redis, then into PostgreSQL. That is very fast, but the problem from lesson 4 comes back. Sam lowers the clock from 15.99 to 12.99 on instance A:

| Time | Memory of A | Memory of B | Redis |
|---|---|---|---|
| Before | 15.99 | 15.99 | 15.99 |
| Sam saves on A | Removed | **15.99, still old** | Removed |
| Priya's page comes from B | | **She sees 15.99** | |

B never looks into Redis, because it finds a copy in its own memory. To solve that, A would have to tell all the others. We don't need this for our shop.

## How to decide

Ask in this order, and stop at the first answer:

```mermaid
flowchart TD
    Q1{"Is the same data<br/>read again and again?"}
    Q1 -- No --> N1["No cache"]
    Q1 -- Yes --> Q2{"Still slow or too much work,<br/>with a good query and index?"}
    Q2 -- No --> N2["No cache"]
    Q2 -- Yes --> Q3{"May it be a little old?"}
    Q3 -- No --> N3["No cache"]
    Q3 -- Yes --> Q4{"Several instances, and a problem<br/>if they disagree or each do the work?"}
    Q4 -- No --> M["In memory"]
    Q4 -- Yes --> R["Redis"]
```

The first three are the questions from lesson 0. Only the fourth is about the place. **Three of the five ends are "no cache".**

## What did we decide, and was it right?

| Data | Read again? | Slow or expensive? | May be old? | Our choice | Honest opinion |
|---|---|---|---|---|---|
| **Menu** (J1) | On every page | No | Yes | Memory, 60 s | Not really needed, but it costs almost nothing |
| **Product** (J2, J3) | Often | No, 2 ms | For a moment | Redis, 60 s, and removed on every change | **Only with really many visitors.** We did it to learn |
| **Bestsellers** (J4) | Often | **Yes** | For minutes | Redis, 5 min, with a lock | **Yes, clearly** |
| **Search by name** | Rarely the same name | No, since it has an index | Yes | None | Right |
| **Price at the checkout** | | | **No** | None (we have no checkout) | Never from a copy |

If this were a new real shop with one instance, we would start with **only the bestsellers, in memory**. Redis would come with the second instance, if it hurts that each one does the work itself.

### Why "read again" matters so much

The **hit rate** is the part of all reads that finds a copy. Say there are 100 reads per second, and copies live for 60 seconds. So 6,000 reads happen while a copy lives:

| What is read | Different entries | In those 6,000 reads | Hit rate |
|---|---|---|---|
| The menu | 1 | 1 miss, 5,999 hits | Almost 100 % |
| Bestsellers | 10 categories | 10 misses, 5,990 hits | Almost 100 % |
| Search by a random name | 100,000 names | Almost every name is new | **Only a few percent** |

In the last row, a cache makes things slower: almost every time, the app asks the cache, finds nothing, and asks the database anyway.

## Try it

**See your own hit rates.** With the app running, paste this into a second PowerShell window:

```powershell
$app = 'http://localhost:8080'
function Get-Count($cache, $result) {
    [int](Invoke-RestMethod "$app/actuator/metrics/cache.gets?tag=cache:$cache&tag=result:$result").measurements[0].value
}
function Show-HitRates {
    foreach ($cache in 'categories', 'products', 'bestsellers') {
        $hits = Get-Count $cache 'hit'
        $misses = Get-Count $cache 'miss'
        "{0,-12} {1,5} hits {2,5} misses   hit rate {3:P0}" -f $cache, $hits, $misses, ($hits / [Math]::Max(1, $hits + $misses))
    }
}
Show-HitRates
```

**1.** Now be Priya for a minute on <http://localhost:8080/shop>: open products, go back, click "Home" a few times. Then run `Show-HitRates` again.

**2.** Be many visitors, and look again:

```powershell
$product = (Invoke-RestMethod "$app/api/products?name=Wall clock").data[0].id
$category = ((Invoke-RestMethod "$app/api/categories").data | Where-Object name -eq 'Home').id
1..50 | ForEach-Object {
    Invoke-RestMethod "$app/api/categories" | Out-Null
    Invoke-RestMethod "$app/api/products/$product" | Out-Null
    Invoke-RestMethod "$app/api/categories/$category/bestsellers" | Out-Null
}
Show-HitRates
```

## What you should see

The numbers count from the start of the app. Ours, right after a start and then step 2:

```text
categories      50 hits     1 misses   hit rate 98%
products        49 hits     1 misses   hit rate 98%
bestsellers     49 hits     2 misses   hit rate 96%
```

- **More visitors, better hit rate.** When you click around alone, it is lower, because copies expire before you come back. So measure with real visitors, not alone.
- **Why 2 misses for one list?** That is the lock from lesson 8. The app looks, finds nothing, takes the lock, and **looks again**, because somebody else may have just stored the list. The query still ran only once.

## `@CacheEvict` and the eviction policy

Both remove entries from the cache, and both are called "evict". But they solve **different problems**:

- **`@CacheEvict`: "this copy is wrong."** Our app removes it, because the data has changed.
- **Eviction policy: "there is no room."** Redis removes something, because its memory is full.

On the whiteboard: you wipe off the price of the clock because it has changed. That is `@CacheEvict`. Your colleague wipes off a number that nobody has asked for in a long time, because the board is full. That is the policy.

| | `@CacheEvict` | Eviction policy |
|---|---|---|
| Why is it removed? | The copy is **old** | The memory is **full** |
| Who decides? | Our app | Redis |
| When? | After Sam's change is saved | When a new entry needs room |
| Which entry? | Exactly the one that changed | One that hasn't been used for a long time |
| Is the removed copy wrong? | Yes | No, it was still correct |
| Where do we set it? | On the method in `ProductService` | In `compose.yaml`, for all of Redis |
| If it's missing | Priya sees an **old price** until the copy expires | A full Redis **refuses new copies**, so more visits ask PostgreSQL |

### Both in one example

Imagine that Redis has room for only 3 products:

| Step | What happens | Who removes what? | In Redis, last used first |
|---|---|---|---|
| 1 | Visitors open the headphones, then the lamp, then the clock | | Clock 15.99, lamp 24.99, headphones 59.99 |
| 2 | Sam changes the clock to 12.99 | **`@CacheEvict`** removes the **clock**, because its price is wrong now | Lamp, headphones |
| 3 | Priya opens the clock: a miss, so PostgreSQL answers | | Clock **12.99**, lamp, headphones |
| 4 | Ben opens a mug: a miss, and there is no room | **The policy** removes the **headphones**, because nobody has used them for the longest time | Mug, clock, lamp |

In step 2 there was enough room, so the policy had nothing to do. In step 4 no price had changed, so `@CacheEvict` had nothing to do. Neither can replace the other: Redis doesn't know that a price has changed in PostgreSQL, and our app doesn't know that Redis is full.

In the code, step 2 is one line:

```java
@CacheEvict(cacheNames = CacheConfig.PRODUCTS, key = "#id")
public ProductResponse changePrice(ProductId id, BigDecimal price, long expectedVersion) {
```

`key = "#id"` means: remove the entry of the product whose `id` was passed in. Spring sends `DEL products::<id>` to Redis after the price is saved.

### When do you use which?

It is not one or the other. Expiry is the third way in which an entry can go:

| Way | Protects you from | Use it |
|---|---|---|
| `@CacheEvict` | Old data after a change **in our app** | When users should see a change at once, and you know which entry it affects |
| Expiry | Old data that nobody removed, for example after a change directly in the database | **Always** |
| Eviction policy | A full memory | **Always**, when Redis is used as a cache |

In our shop:

| Data | `@CacheEvict` | Expiry | Policy |
|---|---|---|---|
| Product | **Yes**, a price must be right at once | 60 s | `allkeys-lru` |
| Bestsellers | **No**. Every sale changes them, so we would remove the list all the time. A few minutes old is fine | 5 min | `allkeys-lru` |
| Menu, in memory | No, it rarely changes | 60 s | `maximumSize=1000` in `application.properties`. It does the same job for the memory of the app |

## The rules we learned

| Rule | Learned in |
|---|---|
| Measure first. Fix the query before you add a cache | 0, 7 |
| Every entry needs an expiry. It saved us again and again | 3, 4, 9 |
| If you change data, remove its copy, after the change is saved | 3, 6 |
| Changes and important decisions read the database, never a copy | 3 |
| Several instances: copies in memory can disagree | 4 |
| Expensive query and many visitors: let only one run it | 8 |
| The shop must work without the cache | 9 |
| Give the cache a memory limit, and say what to remove | 9 |
| Watch the hit rate. A cache with few hits is only extra work | 2, 10 |

## Check your understanding

The shop gets three new pages. It runs on **three instances**. Decide for each: no cache, in memory, or Redis?

1. **"About us"**: a text in the database. It changes once a year, every visitor can open it, and the query takes 1 ms.
2. **"My orders"**: each customer sees their own orders. Most look once after buying. With an index, the query takes 3 ms.
3. **"Trending now"**: the 20 most viewed products of the last hour, on the home page. The query takes 2 seconds. Nobody minds if it is 10 minutes old.

<details>
<summary>Answers</summary>

**1. No cache, or in memory.** The query is cheap, so you don't need one. If you want one, memory is enough: three copies of one small text are no problem, and nobody is hurt by an old one for a minute. Redis would be too much.

**2. No cache.** The first question already says no: each customer has a different list and looks once, so there are almost no hits. Also, somebody who has just bought something wants to see it at once. And a mistake with the key could show one customer the orders of another.

**3. Redis, with an expiry of 10 minutes and a lock.** It is read all the time, it is very expensive, and it may be old:

| | Queries in 10 minutes | Work for the database |
|---|---|---|
| No cache, 10 visitors per second | 6,000 | 12,000 seconds, in only 600. **Impossible** |
| In memory, three instances | 3, if each lets only one request run it | 6 seconds |
| Redis with the lock | **1** | 2 seconds |

Memory would also work here. But then the three instances could show different lists, and Priya would see them change when she reloads.

</details>

**You did it.** This was the last lesson. You started with a note on a desk, and now you can say when a cache helps, where to put it, and what goes wrong. The full list is in the [README](README.md).
