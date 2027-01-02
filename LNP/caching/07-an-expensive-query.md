# Lesson 7: An expensive query

- **Question:** When is a cache really worth it?
- **Roles and journeys:** Priya looks at the bestsellers in "Home" (J4). Alex checks whether the cache protects the database (J5)
- **Time:** about 20 minutes
- **Last updated:** 2027-01-01

Until now our cache saved very little: reading one product by its id takes PostgreSQL about a millisecond anyway. Now we build a page where the database has to work hard.

## The idea

Priya clicks **Home** in the menu and sees what sells best. For that, the database needs two new things, which [lesson 0](00-start-here.md#the-tables) announced:

| New | What it says | Example |
|---|---|---|
| Column `products.category_id` | Which category a product is in | The desk lamp is in "Home" |
| Table `sales` | How many items were sold, and when | The desk lamp: 2 on Monday, 3 on Tuesday |

With the example rows:

| Product in "Home" | Its sales | Sum | Place |
|---|---|---|---|
| Desk lamp | 2 and 3 | **5** | 1 |
| Wall clock | 1 | **1** | 2 |

Three rows are nothing. But think of a real shop:

| | Product page (J2) | Bestsellers (J4) |
|---|---|---|
| Question | "Give me **one** product" | "Add up **all** sales in Home" |
| Rows to read with a million sales | 1 | About 100,000 |
| Rows in the answer | 1 | 10 |

**Reading a lot to answer a little is what makes a query expensive.** And the next visitor asks exactly the same.

## Query first, then the cache

Lesson 0 gave the order: first make the query good, and only then ask for a cache. So we added indexes:

| Index | What it does |
|---|---|
| `products (category_id)` | Finds the products of "Home" without reading all products |
| `sales (product_id, quantity)` | Has both columns that we need, so PostgreSQL doesn't even open the table `sales` |

It is still slow. An index finds rows quickly, but **it can't do the adding up**. The three questions from lesson 0:

| Question | Bestsellers |
|---|---|
| 1. Is the same data read again and again? | **Yes**, every visitor of "Home" gets the same list |
| 2. Is it still expensive, with a good query and index? | **Yes**, it took about half a second |
| 3. Is a slightly old value acceptable? | **Yes**, nobody notices if the list is 5 minutes old |

Three times yes.

## What is new in the code

**1. The query**, in [SaleRepository](../../src/main/java/com/eshop/eshop_app/repository/SaleRepository.java):

```sql
select product, sum(quantity)      -- add up
from sales join products ...
where category = 'Home'
group by product                   -- one sum per product
order by sum(quantity) desc        -- best first
limit 10
```

**2. The cache**, in [BestsellerService](../../src/main/java/com/eshop/eshop_app/service/BestsellerService.java). You know this line by now:

```java
@Cacheable(cacheNames = CacheConfig.BESTSELLERS, unless = "#result.data().isEmpty()")
public BestsellerListResponse findBestsellers(CategoryId categoryId)
```

`unless` means: don't store an empty list. In the code you now see `sync = true` instead, which comes in [lesson 8](08-stampede.md).

**3. Where and how long**, in [CacheConfig](../../src/main/java/com/eshop/eshop_app/config/CacheConfig.java) and [application.properties](../../src/main/resources/application.properties):

| Cache | Where | How long | Why |
|---|---|---|---|
| `categories` | Memory | 60 seconds | Almost never changes |
| `products` | Redis | 60 seconds, and evicted | A price must be right |
| `bestsellers` | Redis | **5 minutes** | One instance does the work, and all of them use the result |

Two decisions are worth a closer look:

- **No `@CacheEvict`.** A new sale changes the list, and a busy shop has sales all the time. If every sale removed the list, we would hardly ever have a hit. So we only use expiry.
- **The list shows no price.** It can be 5 minutes old, so Priya could see 24.99 in the list and 19.99 on the product page. We leave out what must not be old.

## Try it

**1. Stop your apps** with `Ctrl+C`. Then start PostgreSQL, Redis and **one** app, which creates the new table:

```powershell
docker compose up -d --wait
.\mvnw.cmd spring-boot:run
```

**2. See the example.** As Sam, click **Add the example data** on <http://localhost:8080/manage>. Then, as Priya, click **Home** in the menu. The lamp is first with 5, the clock second with 1.

**3. Add a million sales** in a second PowerShell window, in the project folder. Wait until it prints `INSERT 0 1000000`:

```powershell
cd C:\dev-work\eshop-app
docker compose exec postgres psql -U eshop -d eshop -c "insert into sales (id, product_id, quantity, sold_at) select 'TEST' || lpad(n::text, 9, '0'), p.id, 1 + n % 5, now() from generate_series(1, 1000000) n join products p on p.sku = 'EXAMPLE-P' || (1 + n % 3)"
```

**4. Reload the page.** It still says 5 and 1! That is the copy from step 2. It can stay for up to 5 minutes, and we accepted that.

**5. Compare a miss with hits.** This removes the copies, and then measures five requests:

```powershell
$home1 = ((Invoke-RestMethod 'http://localhost:8080/api/categories').data | Where-Object name -eq 'Home').id
$url = "http://localhost:8080/api/categories/$home1/bestsellers"
docker compose exec redis redis-cli DEL "bestsellers::$home1"
1..5 | ForEach-Object { "{0:N0} ms" -f (Measure-Command { Invoke-RestMethod $url }).TotalMilliseconds }
```

The first request is the miss, so it is the slow one: the database adds up the sales. The other four are hits and much faster.

**6. Remove the million again:**

```powershell
docker compose exec postgres psql -U eshop -d eshop -c "delete from sales where id like 'TEST%'"
```

## What we measured

One slow request is not a disaster. Many at the same time are. So we ran a load test with 100,000 products, 10 categories and a million sales, once without `@Cacheable` and once with it. App and PostgreSQL had half a CPU each:

| | Requests per second | Average time | Failed |
|---|---|---|---|
| Without cache | 1 to 2 | 310 ms | 0 % |
| Without cache | 3 to 4 | 6,509 ms | **45 %** |
| Without cache | 5 to 6 | 10,004 ms | **100 %** |
| With cache | 450 to 500 | **2 ms** | **0 %** |

A request fails when it has no answer after 10 seconds. Each row is 30 seconds of the test. The run with the cache sent all its requests but stopped before its final report, so these numbers come from its progress output.

<details>
<summary>Run the load test yourself (optional)</summary>

It needs new tables, so the old load test database must go first. It only holds generated data.

```powershell
cd loadtest
docker compose --profile load down -v
$env:SEED_SALES = 1000000
docker compose up -d --build --wait lb
docker compose run --rm jmeter bestsellers
```

For the run without the cache, put `//` in front of `@Cacheable` in `BestsellerService` and repeat the last two lines, with these smaller steps first. Remove the `//` and close the window afterwards, because it remembers the settings:

```powershell
$env:CAPACITY_STEP_RPS = 1
$env:CAPACITY_MAX_RPS = 6
$env:MAX_P99_MS = 2000
```

</details>

## So when is a cache worth it?

| | Product by id | Search by name | Bestsellers |
|---|---|---|---|
| Work for the database | Tiny | Small, with the index | **Large** |
| Is the same thing asked again? | Popular products, yes | Rarely in our test | **Always** |
| Is an old answer acceptable? | Hardly, it has a price | Hardly | **Yes** |
| Is a cache worth it? | A little | No | **Very much** |

**A cache is worth most when the answer is expensive, often needed, and allowed to be a little old.**

## Check your understanding

"Home" gets 10 visitors per second. Without a cache, each one costs the database half a second of work. We keep the list for 5 minutes.

1. How many times does the query run in 5 minutes, without and with the cache?
2. At 10:00 the list is stored: lamp 5, clock 1. At 10:01 somebody buys 20 clocks. What does Priya see at 10:02, and what at 10:06?
3. Sam changes the price of the lamp. Must we evict the bestseller list?

<details>
<summary>Answers</summary>

**1. 3,000 times without, once with.** 10 visitors x 300 seconds = 3,000.

And without a cache it wouldn't even work, because work arrives faster than the database can finish it. Say it does one query at a time. Each takes half a second, so it finishes 2 per second, but 10 new ones arrive:

| After second | Arrived so far | Finished so far | Still waiting |
|---|---|---|---|
| 1 | 10 | 2 | **8** |
| 2 | 20 | 4 | **16** |
| 3 | 30 | 6 | **24** |
| 10 | 100 | 20 | **80** |

The line only grows. If Priya comes after 10 seconds, 80 queries are ahead of her: 80 x 0.5 = **40 seconds** of waiting. A database that runs 5 of these queries at the same time could just keep up, but it would have no time left for anything else.

**2. The old list, then the new one.**

| Time | Priya sees | Why |
|---|---|---|
| 10:02 | Lamp 5, clock 1 | The copy is 2 minutes old |
| 10:06 | **Clock 21**, lamp 5 | The copy expired at 10:05, so the sales were added up again |

**3. No.** The list doesn't show the price. If it did, we would have to evict it, or accept two different prices. That is why we left it out.

</details>

**Next:** the list expires every 5 minutes. What if 1,000 visitors come at exactly that moment, and all of them miss? That is [lesson 8](08-stampede.md).
