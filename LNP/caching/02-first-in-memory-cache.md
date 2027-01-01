# Lesson 2: The first in-memory cache

- **Question:** What are a hit and a miss?
- **Role and journey:** Priya, shopper. She sees the category menu (J1)
- **Time:** about 10 minutes
- **Last updated:** 2027-01-01

> **Already at lesson 3 or later?** Copies now expire after 60 seconds, so you get a new miss every minute, and the menu no longer waits for a restart. Since lesson 6, the settings of the menu are in `eshop.cache.categories.spec`.

In lesson 1 the app asked the database the same question for every page. Now it remembers the answer.

## The idea

The app looks in the cache first. There are only two possibilities:

- **Miss:** the answer is not there. Ask the database, and keep a copy.
- **Hit:** the answer is there. Use it, and leave the database alone.

```mermaid
sequenceDiagram
    actor Priya
    participant App
    participant Cache as Cache (memory of the app)
    participant DB as PostgreSQL
    Priya->>App: open the shop
    App->>Cache: do you have the menu?
    Cache-->>App: no (MISS)
    App->>DB: which categories are there?
    DB-->>App: Electronics, Home
    App->>Cache: keep this
    Priya->>App: open the desk lamp
    App->>Cache: do you have the menu?
    Cache-->>App: Electronics, Home (HIT)
```

**In-memory** means that the copy is in the memory of the app itself. Nothing has to travel over a network. But the copy is gone when the app stops.

## What is new in the code

**1. One annotation** on the method from lesson 1, in [CategoryService](../../src/main/java/com/eshop/eshop_app/service/CategoryService.java):

```java
@Cacheable(cacheNames = CacheConfig.CATEGORIES, unless = "#result.isEmpty()")   // new
@Transactional(readOnly = true)
public List<CategoryResponse> findCategories() { ... }                          // unchanged
```

Spring puts a helper, called a **proxy**, in front of `CategoryService`. It checks the cache before your method:

```mermaid
flowchart LR
    C["Shop page<br/>or API"] --> P["Helper from Spring<br/>in the cache?"]
    P -->|"hit: return the copy"| C
    P -->|"miss"| M["findCategories()"]
    M --> D[("PostgreSQL")]
```

On a hit, **your method doesn't run at all**.

`unless` means: don't keep an empty menu. Otherwise a new shop would remember "no categories" and never show the first ones.

**2. The cache itself** is [Caffeine](https://github.com/ben-manes/caffeine), a popular cache library for Java. Its settings are in [application.properties](../../src/main/resources/application.properties):

```properties
spring.cache.type=caffeine
spring.cache.cache-names=categories
spring.cache.caffeine.spec=maximumSize=1000,recordStats
```

| Setting | Meaning |
|---|---|
| `cache-names` | We have one cache, called `categories`. It holds one entry: the whole menu |
| `maximumSize` | At most 1,000 entries, so a cache can never fill the app's memory without limit |
| `recordStats` | Count hits and misses |

**3. A switch**, `@EnableCaching`, in [CacheConfig](../../src/main/java/com/eshop/eshop_app/config/CacheConfig.java). Without it, Spring ignores `@Cacheable`. It also puts the cache in front of the transaction, so a hit doesn't even need a database connection.

## Try it

**1. Restart the app**, so that the cache and all counters start empty: `.\mvnw.cmd spring-boot:run`

**2. Ask for the menu once.** In a second PowerShell window:

```powershell
Invoke-RestMethod http://localhost:8080/api/categories | Out-Null
```

**3. Read three numbers** as Alex. You can paste all three lines together:

```powershell
'Database: ' + (Invoke-RestMethod 'http://localhost:8080/actuator/metrics/spring.data.repository.invocations?tag=method:findAllByOrderByName').measurements[0].value
'Hits:     ' + (Invoke-RestMethod 'http://localhost:8080/actuator/metrics/cache.gets?tag=cache:categories&tag=result:hit').measurements[0].value
'Misses:   ' + (Invoke-RestMethod 'http://localhost:8080/actuator/metrics/cache.gets?tag=cache:categories&tag=result:miss').measurements[0].value
```

**4. Repeat the 100 requests from lesson 1**, then run the three lines again:

```powershell
1..100 | ForEach-Object { Invoke-RestMethod http://localhost:8080/api/categories | Out-Null }
```

**5. Open <http://localhost:8080/shop>** and click through some products. Run the three lines once more.

## What you should see

| After | Database | Hits | Misses |
|---|---|---|---|
| The first request | 1 | 0 | 1 |
| 100 more requests | **1** | 100 | 1 |
| One shop page | **1** | 101 | 1 |

In lesson 1, 100 requests were 100 questions to the database. Now they are none. The shop pages and the API share the same copy, because both call the same method.

The **hit rate** tells you how well a cache works: hits ÷ (hits + misses). Here it is 101 ÷ 102 = 99%.

### Is it faster too?

| `GET /api/categories` | Half of the requests took less than |
|---|---|
| Without the cache | 4 ms |
| With the cache | 0.7 ms |

Measured on this computer: 9,000 requests, one after the other, with app and database on the same machine.

Nobody notices 3 ms. **The real gain here is the work the database no longer does.**

## There is a catch

We added a category "Garden" directly in the database and opened the menu again:

| | Categories |
|---|---|
| Database | Electronics, **Garden**, Home |
| Menu | Electronics, Home |

The app doesn't know that its copy is old, and today it keeps the copy **until it restarts**. For a menu that changes a few times a year we can live with that for one lesson. For a price we could not.

## Check your understanding

1. The app restarts. Is the next request for the menu a hit or a miss?
2. 1,000 requests had 950 hits. What is the hit rate, and how often did we ask the database?
3. We add a method `countCategories()` to `CategoryService`, and it calls `findCategories()` in the same class. Does that call use the cache?

<details>
<summary>Answers</summary>

1. A miss. The copy was in the memory of the app, and that is gone.
2. 950 ÷ 1,000 = 95%. The other 50 were misses, so we asked the database 50 times.
3. No. There are two objects: the helper, which checks the cache, and the real `CategoryService`. Other classes get the helper. But inside the real object, `findCategories()` means `this.findCategories()`, and `this` is the real object, so the call never passes the helper. There is no error, just no caching. The solution is to put the cached method in a different class from its caller.

</details>

**Next:** in [lesson 3](03-old-data.md) we cache the product page too. Then Sam changes a price, and Priya sees the old one.
