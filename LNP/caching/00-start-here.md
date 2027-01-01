# Lesson 0: Start here

- **Question:** What are we building, and why?
- **Time:** about 20 minutes: read, then click through the shop
- **Last updated:** 2027-01-01

## What is a cache?

You need a phone number. You look it up in the phone book, which is slow, and write it on a note on your desk. Next time you read the note.

| Everyday | In our eshop |
|---|---|
| Phone book: complete and correct, but slow | PostgreSQL |
| Note on the desk: fast, but holds only a few numbers | Cache |
| The number changes, and your note is wrong | Old data, the main problem of every cache |

**A cache is a fast copy of data that you need again and again.** The database stays the place where the truth is.

## Who uses the shop?

| Role | Person | What they do | How many | If caching goes wrong |
|---|---|---|---|---|
| **Shopper** | Priya | Looks at products. Only reads | Thousands at once | Sees an old price, or waits |
| **Catalog manager** | Sam | Works for the shop, maintains products and prices. Reads and writes | A few | "I changed the price. Why does the shop still show the old one?" |
| **Operations engineer** | Alex | Keeps the app and the database running. Uses Grafana, not the shop | One or two | The database is overloaded, or the shop is down |

Thousands of people read the same things, and a few change them. **Much reading and little changing is what makes a cache useful.**

In the lessons you play all three. The app has no login, so these roles are not enforced: today anyone can change a price.

## What do they do?

| # | Role | Journey | Request |
|---|---|---|---|
| J1 | Shopper | Priya opens the shop and sees the category menu | `GET /api/categories` (added in lesson 1) |
| J2 | Shopper | Priya opens the page of a desk lamp | `GET /api/products/{id}` (exists) |
| J3 | Catalog manager | Sam lowers the price of the lamp | `PUT /api/products/{id}` (exists) |
| J4 | Shopper | Priya looks at the bestsellers in "Home" | `GET /api/categories/{id}/bestsellers` (added in lesson 7) |
| J5 | Operations engineer | Alex checks whether the cache protects the database | Grafana and `redis-cli` |

As one story:

1. Priya opens the shop (J1) and looks at the desk lamp for 24.99 (J2).
2. Sam lowers the price to 19.99 (J3).
3. Priya reloads the page. **Which price does she see?** That is lesson 3.
4. Later, thousands of shoppers open the bestsellers together (J4), and Alex watches the database (J5). Those are lessons 7 to 9.

Each journey is here for a reason:

| Journey | Read | Changed | What it teaches |
|---|---|---|---|
| J1 Category menu | On every visit | A few times a year | The easiest cache |
| J2 + J3 Product | Often | Sometimes | Old data |
| J4 Bestsellers | Often | With every sale | An expensive query, and many users at once |

## See it in the browser

Start Docker Desktop, then run this in the project folder. It also starts the database:

```powershell
.\mvnw.cmd spring-boot:run
```

Open <http://localhost:8080> and play the story:

1. Choose **Sam** and click **Add the example data**.
2. Choose **Priya** and open the desk lamp. It costs 24.99 (J2).
3. Open a second browser tab as **Sam** and change the price to 19.99 (J3).
4. Go back to Priya's tab and **reload**. She sees 19.99, and the version went up by one.

Before we have a cache, step 4 always works, because every page asks the database. **Remember this moment:** in [lesson 3](03-old-data.md) we cache the product, and then it needs extra care to keep step 4 working.

- **Colors:** blue pages belong to Priya, orange pages to Sam.
- **Sam's page** can also search, add, edit and delete products. The story above only needs the price.
- **The box at the bottom** of each page shows the journey, whether it reads or writes, and the matching API request.
- The category menu (J1) is at the top of every shop page since lesson 1. Since lesson 7, each category in it leads to its bestsellers (J4).

The pages and the API use the same `ProductService`. That is where the cache will go, so both will get it at once:

```mermaid
flowchart LR
    B["Browser"] --> U["Pages"]
    C["curl, load test"] --> A["API"]
    U --> S["ProductService<br/>the cache will go here"]
    A --> S
    S --> D[("PostgreSQL")]
```

## The tables

We add tables when a lesson needs them. `products` was there from the start, and `categories` came in lesson 1. `sales` and `products.category_id` came in lesson 7.

```mermaid
erDiagram
    CATEGORIES |o--o{ PRODUCTS : "groups"
    PRODUCTS ||--o{ SALES : "is sold in"
    CATEGORIES {
        varchar id PK
        varchar name
    }
    PRODUCTS {
        varchar id PK
        varchar name
        numeric price
        varchar category_id FK "new, optional"
    }
    SALES {
        varchar id PK
        varchar product_id FK
        int quantity
        timestamp sold_at
    }
```

The diagram shows only the important columns.

### Example

**categories**

| id | name |
|---|---|
| C1 | Home |
| C2 | Electronics |

**products**

| id | name | price | category_id |
|---|---|---|---|
| P1 | Desk lamp | 24.99 | C1 |
| P2 | Wall clock | 15.99 | C1 |
| P3 | Headphones | 59.99 | C2 |

**sales**

| id | product_id | quantity | sold_at |
|---|---|---|---|
| S1 | P1 | 2 | Monday |
| S2 | P2 | 1 | Monday |
| S3 | P1 | 3 | Tuesday |
| S4 | P3 | 4 | Tuesday |

Follow the arrows for "bestsellers in Home" (J4):

1. Home is C1. Its products are P1 and P2.
2. Add up their sales: P1 has 2 + 3 = 5, and P2 has 1.
3. Sort: **1. Desk lamp (5), 2. Wall clock (1)**.

With 4 sales this is easy. With a million, the database would add up many rows again for every visitor, and get the same answer each time.

`sales` is simplified: there are no orders, customers or payments. We only need something to add up.

### Who uses the sales data?

Nobody opens the `sales` rows themselves. People see only a result calculated from them:

| Role | What they see | In our lessons? |
|---|---|---|
| **Shopper** (Priya) | The bestseller list: "Desk lamp is number 1". Never the single sales | Yes, J4 |
| **Catalog manager** (Sam) | In a real shop: a report, to decide what to reorder or discount | No |

And who creates the rows? In a real shop, every purchase adds one. We have no checkout, so test data fills the table.

### How they are related, and why

| Relationship | In words | Type | Stored in |
|---|---|---|---|
| Category → product | "Home" contains the desk lamp and the wall clock | One to many | `products.category_id` |
| Product → sale | The desk lamp was sold on Monday and on Tuesday | One to many | `sales.product_id` |
| Category → sale | "Home" sold 6 items | **Indirect**, through the product | Nowhere, it is calculated |

The link is always stored on the "many" side. A product has one category, so one column is enough. A category has many products, and a list of them doesn't fit into one column.

Why we designed it this way:

| Decision | Why |
|---|---|
| A product has **at most one** category | Keeps the example simple. In many real shops a product can be in several, which needs an extra table between the two |
| The category is **optional** | The products we already have don't have one, and must stay valid |
| A sale **must** have a product | "3 sold", but of what? Without a product the row means nothing |
| A sale doesn't store the category | The product already knows it. Storing it twice means that the two can disagree |

### Why this matters for caching

A cached answer can be built from several tables. **When one of them changes, every cached answer that used it can be old:**

| What changes | Category menu (J1) | Product page (J2) | Bestsellers (J4) |
|---|---|---|---|
| A category is renamed | **Old** | fine | fine |
| The price of a product (J3) | fine | **Old** | **Old**, if the list shows prices |
| A product moves to another category | fine | **Old**, if the page shows the category | **Old**, for both categories |
| A new sale | fine | fine | **Old** |

Read it column by column:

- **The menu** depends on one table that rarely changes, so it is easy to cache.
- **The bestsellers** depend on all three tables, and a sale happens all the time. Keeping them always exact is hard, so we will accept a list that is a few minutes old.

The more relationships an answer uses, the harder it is to know when its copy is old.

## Why not cache the search by name?

It was our slow request, so it seems the obvious choice. But:

- **It is already fast.** With the index it answered 400 requests per second, half of them within 1 ms ([results](../GUIDE-load-testing.md#3-by-name)).
- **It rarely repeats in our test.** The test picks one of 100,000 names at random, so a copy would seldom be used again.

So the order is: **first fix the query, then ask whether a cache is still needed.**

## Three questions before you cache anything

1. Is the same data read again and again?
2. Is it still slow or expensive, with a good query and index?
3. Is it acceptable if users see a slightly old value?

Three times yes: a good candidate. If the answer to 3 is no, be very careful.

The menu (J1) gets only a weak yes for question 2, because its query is cheap. We start with it because it is the simplest way to *see* a cache work.

## Check your understanding

1. Who reads and who writes in our shop, and why does that matter for caching?
2. Sam moves the wall clock from Home to Electronics. Which row changes?
3. Should we cache the number of items left in stock, and use it to decide whether Priya can still buy?

<details>
<summary>Answers</summary>

1. Thousands of shoppers read, and a few catalog managers write. So one copy can serve many reads before it becomes old.
2. Only P2 in `products`: its `category_id` changes from C1 to C2. `categories` and `sales` stay the same.
3. No. It changes with every purchase, and an old value would let us sell something that is gone. Showing "in stock" on a page is less critical, but the decision at checkout must use the database.

</details>

## Where the topics of the video come

You don't need these words yet. This is only the map for [the video](https://www.youtube.com/watch?v=3r3NkIM-E10).

| Chapter | Lesson |
|---|---|
| 1. The annotation everyone uses | 2 |
| 2. How Redis stores data, 3. Why Redis is fast | 5 |
| 4. Cache hit and cache miss | 2 |
| 5. Time to live (TTL) | 3, and 5 for Redis |
| 6. Eviction policies | 9 |
| 7. Cache stampede | 8 |
| 8. Spring Boot and Redis | 6 |
| 9. Best practices | 10 |

**Next:** [lesson 1](01-without-a-cache.md) adds the category menu, without a cache, and counts how often we ask the database the same thing.
