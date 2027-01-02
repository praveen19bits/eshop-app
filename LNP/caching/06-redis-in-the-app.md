# Lesson 6: Redis in the app

- **Question:** Does Redis fix lesson 4?
- **Roles and journeys:** Priya opens a product page (J2). Sam changes the product (J3)
- **Time:** about 20 minutes
- **Last updated:** 2027-01-01

In lesson 4, instance B showed an old price for up to 60 seconds. In lesson 5 you typed the Redis commands yourself. Now the app sends them, and we repeat the test.

## The idea

We move **one** of our two caches:

| Cache | Where now? | Why |
|---|---|---|
| `products` | **Redis**, shared | Prices change, and every instance must notice |
| `categories` (the menu) | Still in memory | It almost never changes, and in memory is faster |

```mermaid
flowchart TD
    A["Instance A<br/>own copy of the menu"] --> R["Redis<br/>products"]
    B["Instance B<br/>own copy of the menu"] --> R
    A --> D[("PostgreSQL")]
    B --> D
```

## What is new in the code

**1. `ProductService` stays the same.** These lines are from lesson 3:

```java
@Cacheable(CacheConfig.PRODUCTS)
public ProductResponse getProduct(ProductId id)

@CacheEvict(cacheNames = CacheConfig.PRODUCTS, key = "#id")
public ProductResponse changePrice(ProductId id, ...)
```

They only say "use the cache `products`". **Where** that cache lives is decided somewhere else. Now they become the commands from lesson 5:

| In the code | Sent to Redis |
|---|---|
| `@Cacheable`, looking for a copy | `GET products::<id>` |
| `@Cacheable`, storing after a miss | `SET products::<id> {...} EX 60` |
| `@CacheEvict` | `DEL products::<id>` |

**2. [CacheConfig](../../src/main/java/com/eshop/eshop_app/config/CacheConfig.java) decides where each cache lives.** This is the main change:

```java
return new CompositeCacheManager(inMemory(...), redis(...));
```

It looks up each cache by its name: `categories` is found in memory, `products` in Redis. For Redis we set four things:

| Setting | Why |
|---|---|
| `entryTtl` | The expiry of 60 seconds. Without it, copies would never expire |
| JSON for the value | Redis can't store a Java object, so the product becomes text and back again |
| The id as the key | So that you can read the keys: `products::0SQ32JS7W891V` |
| `immediateWrites` | The app waits until Redis has evicted. See [the example below](#why-immediatewrites) |

**3. [compose.yaml](../../compose.yaml)** starts Redis next to PostgreSQL.

## Who uses `cacheManager`?

You find no call to `cacheManager` in our main code, because **Spring calls it**. It works like a receptionist: you give the name of a cache, and it tells you where that cache is.

**When the app starts,** Spring sees `@Bean`, runs the method once and keeps the result. The receptionist now knows two places:

| Cache name | Where it is |
|---|---|
| `categories` | Memory of this app |
| `products` | Redis |

**When Priya opens the wall clock,** her page calls `getProduct`, which has `@Cacheable(CacheConfig.PRODUCTS)` above it. `PRODUCTS` is only the text `"products"`:

```mermaid
sequenceDiagram
    participant Page as Shop page
    participant S as Helper from Spring
    participant M as cacheManager
    participant R as Redis
    participant P as ProductService
    Page->>S: getProduct(clock)
    S->>M: which cache is "products"?
    M-->>S: the one in Redis
    S->>R: GET products::clock
    alt hit
        R-->>S: the copy
    else miss
        S->>P: run the real getProduct
        P-->>S: product from PostgreSQL
        S->>R: SET products::clock ... EX 60
    end
    S-->>Page: the product
```

The helper is the proxy from lesson 2. In plain Java, it does roughly this for you:

```java
Cache cache = cacheManager.getCache("products");          // here it is used
ProductResponse copy = cache.get(id, ProductResponse.class);
if (copy != null) {
    return copy;                                          // hit
}
ProductResponse product = productService.getProduct(id);  // miss
cache.put(id, product);
return product;
```

This is why `ProductService` didn't change. In lesson 3 the name `"products"` led to memory, and now it leads to Redis.

## Why `immediateWrites`?

It answers one question: **after the app tells Redis "remove this copy", does it wait for "done"?**

Sam changes the wall clock from 15.99 to 12.99, and Redis still holds the copy with 15.99. The times are invented, to show the order. In reality the gap is usually very short.

**Without it (the default), the app doesn't wait:**

| Time | What happens | Copy in Redis |
|---|---|---|
| 0 ms | The app saves 12.99 in PostgreSQL | 15.99 |
| 1 ms | The app sends `DEL` and doesn't wait | 15.99 |
| 2 ms | Sam sees "Wall clock now costs 12.99" | 15.99 |
| 3 ms | Priya opens the clock: a hit, **15.99, old** | 15.99 |
| 4 ms | Redis carries out the `DEL` | removed |

**With it, the app waits:**

| Time | What happens | Copy in Redis |
|---|---|---|
| 0 ms | The app saves 12.99 in PostgreSQL | 15.99 |
| 1 ms | The app sends `DEL` and waits | 15.99 |
| 2 ms | Redis carries it out and answers "done" | removed |
| 3 ms | Sam sees "Wall clock now costs 12.99" | removed |
| 4 ms | Priya opens the clock: a miss, so the app asks PostgreSQL. **12.99** | 12.99 |

With the whiteboard from lesson 5: wait until your colleague says "it's wiped" before you tell everyone that the number has changed.

The price is that Sam's save takes slightly longer. That is a good trade, because he saves rarely. Priya's hits don't get slower.

## Try it

**1. Stop both apps** with `Ctrl+C`, if they are still running from lesson 4.

**2. Start PostgreSQL and Redis:**

```powershell
docker compose up -d --wait
```

Don't skip this. If PostgreSQL is already running, `spring-boot:run` starts nothing else, and Redis would be missing.

**3. Start A, and then B** in a second window, as in lesson 4:

```powershell
.\mvnw.cmd spring-boot:run
```

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=8082"
```

**4. Repeat lesson 4.** As Sam, open the price form of the wall clock on <http://localhost:8080/manage> and type a new price, but don't save yet. Paste this into a third window, then save:

```powershell
$id = (Invoke-RestMethod 'http://localhost:8080/api/products?name=Wall clock').data[0].id
1..15 | ForEach-Object {
    $a = (Invoke-RestMethod "http://localhost:8080/api/products/$id").price
    $b = (Invoke-RestMethod "http://localhost:8082/api/products/$id").price
    "$(Get-Date -Format HH:mm:ss)  A (8080): $a   B (8082): $b"
    Start-Sleep 2
}
```

**5. Look into Redis.** Use the same window, so that `$id` is still known:

```powershell
Invoke-RestMethod "http://localhost:8082/api/products/$id" | Out-Null
docker compose exec redis redis-cli GET "products::$id"
docker compose exec redis redis-cli TTL "products::$id"
```

You see the product as text, and how many seconds it has left.

## What you should see

In step 4, both columns change **together**. We played the same story as in lesson 4:

| What we did | Lesson 4, B in memory | Lesson 6, B with Redis |
|---|---|---|
| Changed a price on A | Old price for up to 60 seconds | **New price at once** |
| Deleted a product on A | Page still opened for up to 60 seconds | **"This product doesn't exist" at once** |
| Opened the same 2 products on A, then on B | 2 misses on B | **0 misses, 2 hits on B** |

We also changed the price 50 times on A and read it on B right after each change. B showed an old price **0 times**.

So the answer is **yes, Redis fixes lesson 4**. B even uses what A has already read.

## What Redis did not fix

- **A change directly in the database.** Nobody sends `DEL`, so the old price stays for up to 60 seconds, as in lesson 3.
- **A new problem: Redis can fail.** We stopped Redis and opened a product: error 500. The product was safe in PostgreSQL, but the app couldn't ask its cache. The product list still worked, because it isn't cached. We solve this in [lesson 9](09-when-redis-has-problems.md).

## Check your understanding

It is 10:00. The wall clock costs 15.99, and A and B both use Redis. Redis is empty. This happens:

| Time | What happens |
|---|---|
| 10:00:00 | Priya opens the clock on A |
| 10:00:10 | Priya opens the clock on B |
| 10:00:20 | Sam changes the price to 12.99 on A |
| 10:00:30 | Priya opens the clock on B |

1. Which of Priya's three visits are hits, and which are misses?
2. At 10:00:40 we restart B. At 10:00:50 Priya opens the clock on B. Hit or miss?
3. Sam adds a new category on A. Can the menu on B be old?

<details>
<summary>Answers</summary>

**1. Miss, hit, miss.**

| Time | Redis | Priya sees |
|---|---|---|
| 10:00:00 on A | Miss. A asks the database and stores 15.99 | 15.99 |
| 10:00:10 on B | **Hit**, the copy that A stored | 15.99 |
| 10:00:20 | Sam saves, A removes the copy | |
| 10:00:30 on B | Miss. B asks the database and stores 12.99 | **12.99** |

**2. A hit.** B stored the copy at 10:00:30 **in Redis**, not in its own memory. So it survives the restart, and is only 20 seconds old.

**3. Yes, for up to 60 seconds.** The menu is still in the memory of each instance, as in lesson 4. We accept that: nobody is hurt if a new category shows up a minute later.

</details>

**Next:** so far our queries were cheap, so the cache saved little. In [lesson 7](07-an-expensive-query.md) we build the bestsellers, an expensive query, and measure what a cache is really worth.
