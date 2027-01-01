# Lesson 3: Old data

- **Question:** What if the price changes?
- **Roles and journeys:** Priya opens a product page (J2). Sam changes the product (J3)
- **Time:** about 15 minutes
- **Last updated:** 2027-01-01

> **Already at lesson 6 or later?** The product cache is in Redis now, so its expiry is in `eshop.cache.products.time-to-live`. The exercises still work the same.

In lesson 2 we cached the menu, which almost never changes. Now we cache the product page, and prices do change.

## The problem

We first added only `@Cacheable` to the product page, and nothing else. Then we played the story:

```mermaid
sequenceDiagram
    actor Priya
    actor Sam
    participant Cache
    participant DB as PostgreSQL
    Priya->>DB: open the lamp (miss)
    DB-->>Cache: keep a copy: 24.99
    Sam->>DB: new price: 19.99
    Note over Cache: still 24.99, nobody told it
    Priya->>Cache: reload
    Cache-->>Priya: 24.99 (hit, but old)
```

The cache did its job: it returned its copy. But **nobody told it that the copy is old**. It got worse when Sam deleted the product: Priya could still open its page.

## Two solutions

Think of the note with a phone number on your desk:

| Solution | With the note | In the app |
|---|---|---|
| **Expiry**, or TTL (time to live) | You throw every note away after a day, and look the number up again | The cache drops a copy after 60 seconds |
| **Eviction** | Your friend calls: "I have a new number". You throw that one note away at once | When Sam saves, the app removes that product's copy |

We use **both**, because each covers what the other can't:

| What happens | Eviction helps? | Expiry helps? |
|---|---|---|
| Sam changes a price in our app | **Yes, at once** | Yes, but up to 60 seconds late |
| Someone changes the price directly in the database | No, our app doesn't notice | **Yes**, after 60 seconds at most |
| A programmer forgets to evict in a new method | No | **Yes**, after 60 seconds at most |

**Eviction makes changes visible quickly. Expiry is the safety net.**

## What is new in the code

**1. Cache the product**, in [ProductService](../../src/main/java/com/eshop/eshop_app/service/ProductService.java):

```java
@Cacheable(CacheConfig.PRODUCTS)
public ProductResponse getProduct(ProductId id)
```

The menu was one entry. Here the parameter `id` is the key, so there is one entry per product:

| Key | Value |
|---|---|
| Id of the desk lamp | Desk lamp, 24.99 |
| Id of the wall clock | Wall clock, 15.99 |

**2. Expiry**, one setting for both caches, in [application.properties](../../src/main/resources/application.properties):

```properties
spring.cache.caffeine.spec=maximumSize=1000,expireAfterWrite=60s,recordStats
```

The 60 seconds start when the copy is stored. Reading it doesn't extend them.

**3. Eviction**, on every method that changes a product:

```java
@CacheEvict(cacheNames = CacheConfig.PRODUCTS, key = "#id")
public ProductResponse changePrice(ProductId id, ...)
```

`key = "#id"` means: remove only the entry of this product. The other products keep their copies. The same line is on `updateProduct` and `deleteProduct`.

**4. Sam never gets a copy.** His forms use a second method, `getCurrentProduct`, which always asks the database. If you want to change something, you must start from the real value.

## Try it

Restart the app: `.\mvnw.cmd spring-boot:run`. If you don't have the example products, click **Add the example data** as Sam.

**1. Eviction.**

1. As Priya, open the wall clock. Now a copy is in the cache.
2. In a second browser tab, as Sam, change its price.
3. Reload Priya's tab. She sees the **new** price at once.

**2. Expiry.** Now change the price behind the app's back. Paste all of this into a second PowerShell window:

```powershell
$clock = (Invoke-RestMethod 'http://localhost:8080/api/products?name=Wall clock').data[0]
$page = "http://localhost:8080/api/products/$($clock.id)"
"Before: $((Invoke-RestMethod $page).price)"
docker exec eshop-app-postgres-1 psql -U eshop -d eshop -c "update products set price = price + 1, version = version + 1 where sku = 'EXAMPLE-P2'"
1..14 | ForEach-Object {
    "$(Get-Date -Format HH:mm:ss)  product page: $((Invoke-RestMethod $page).price)   list: $((Invoke-RestMethod 'http://localhost:8080/api/products?name=Wall clock').data[0].price)"
    Start-Sleep 5
}
```

It opens the product, so that a copy is in the cache, raises the price by 1 in the database, and then asks every 5 seconds. It uses the API, which shares the cache with Priya's page:

```text
Before: 10.00
15:32:58  product page: 10.00   list: 11.00     <- old copy
...
15:33:53  product page: 10.00   list: 11.00     <- old copy
15:33:58  product page: 11.00   list: 11.00     <- expired, read again
```

Your prices will differ. The list is not cached, so it is always right.

**If you try it in the browser** and see the new price at once, there was no copy to show. Two common reasons:

- You looked at the **product list**. Open the page of the wall clock itself.
- The copy was **older than 60 seconds**. The time runs from when the copy was stored, and a reload doesn't restart it.

**3. See the problem yourself (optional).** Put `//` in front of the `@CacheEvict` line above `changePrice`, restart the app and repeat part 1. Now Priya sees the old price. Remove the `//` again afterwards.

## What you should see

We played the story in both versions:

| Sam does this | Only `@Cacheable` and expiry | With eviction too |
|---|---|---|
| Changes the price | Priya saw the old price for **61 seconds** | **New price at once** |
| Deletes the product | Priya could still open the page | **"This product doesn't exist"** |
| *(Someone changes the database directly)* | | Old price for 60 seconds, then the new one |

## How long should the expiry be?

There is no correct number. Ask: **how long may this be wrong?**

| Shorter, for example 5 seconds | Longer, for example 1 hour |
|---|---|
| Old data disappears quickly | Old data can stay for a long time |
| More misses, more work for the database | Fewer misses, less work |

And some decisions should never use a copy. If we had a checkout, it would have to read the price from the database.

## Check your understanding

1. Sam changes the lamp. Is the next request for the **wall clock** a hit or a miss, if its copy is 10 seconds old?
2. We now have eviction. Why do we keep the expiry?
3. We add a method `applyDiscount(id)` that lowers a price. What must we not forget, and what happens if we do?

<details>
<summary>Answers</summary>

1. A hit. Only the lamp's entry was removed.
2. For changes that our app doesn't see, such as one made directly in the database, and for mistakes in our code. Without it, an old copy could stay until the app restarts.
3. `@CacheEvict`. Without it, shoppers see the old price for up to 60 seconds. There is no error message, which makes this easy to miss.

</details>

**Next:** so far we have run one app. In [lesson 4](04-two-app-instances.md) we run two at the same time. Sam changes a price, and one of them doesn't know about it.
