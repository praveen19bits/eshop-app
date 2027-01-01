# Lesson 1: Without a cache

- **Question:** How often do we ask the database the same thing?
- **Role and journey:** Priya, shopper. She opens the shop and sees the category menu (J1)
- **Time:** about 10 minutes
- **Last updated:** 2027-01-01

> **Already at lesson 2 or later?** The app now has a cache, so the counter below stays at 1. This page describes the app before that.

There is no cache in this lesson. We first look at the problem, so that in lesson 2 you can see what a cache changes.

## The idea

The menu is at the top of **every** shop page. So each page Priya opens asks the database for it again:

```mermaid
sequenceDiagram
    actor Priya
    participant App
    participant DB as PostgreSQL
    Priya->>App: open the shop
    App->>DB: which categories are there?
    DB-->>App: Electronics, Home
    Priya->>App: open the desk lamp
    App->>DB: which categories are there?
    DB-->>App: Electronics, Home
    Priya->>App: open the wall clock
    App->>DB: which categories are there?
    DB-->>App: Electronics, Home
```

Three questions, three times the same answer. The app forgets the answer as soon as the page is finished.

The diagram shows only the menu. Each page also asks for its products.

## What is new in the code

**A table**, `categories`, with an id and a unique name. Products are not linked to it yet, so the names in the menu are not clickable. That comes in lesson 7.

**A service method** that reads it, in [CategoryService](../../src/main/java/com/eshop/eshop_app/service/CategoryService.java):

```java
@Transactional(readOnly = true)
public List<CategoryResponse> findCategories() {
    return this.categoryRepository.findAllByOrderByName()   // one SQL query, every time
        .stream()
        .map((category) -> new CategoryResponse(category.getId().value(), category.getName()))
        .toList();
}
```

**Two users of that method:**

| Who calls it | When | Code |
|---|---|---|
| The shop pages | Before every page, because of `@ModelAttribute` | [ShopController](../../src/main/java/com/eshop/eshop_app/controller/ui/ShopController.java) |
| `GET /api/categories` | On every request | [CategoryController](../../src/main/java/com/eshop/eshop_app/controller/CategoryController.java) |

Both go through `findCategories()`. Remember this method: it is the only place we change in lesson 2.

**A counter you can read.** Spring already counts every call to a repository. We only made the numbers visible at `/actuator/metrics`, and not in production.

## Try it

Start the app if it isn't running: `.\mvnw.cmd spring-boot:run`

**1. Create the categories.** Open <http://localhost:8080/manage> as Sam and click **Add the example data**. Products you already have stay as they are.

**2. Look at the menu.** Open <http://localhost:8080/shop> as Priya. Above the products you see *Electronics* and *Home*.

**3. Read the counter.** Now you are Alex. In a second PowerShell window:

```powershell
(Invoke-RestMethod 'http://localhost:8080/actuator/metrics/spring.data.repository.invocations?tag=method:findAllByOrderByName').measurements
```

`COUNT` is the number of times the app has asked for the menu since it started. Write it down.

**4. Visit the shop.** As Priya, open the product list and then three products, using the links and not the Back button. Read the counter again:

```powershell
(Invoke-RestMethod 'http://localhost:8080/actuator/metrics/spring.data.repository.invocations?tag=method:findAllByOrderByName').measurements
```

**5. Now 100 requests:**

```powershell
1..100 | ForEach-Object { Invoke-RestMethod http://localhost:8080/api/categories | Out-Null }
(Invoke-RestMethod 'http://localhost:8080/actuator/metrics/spring.data.repository.invocations?tag=method:findAllByOrderByName').measurements
```

## What you should see

| Step | Counter goes up by | Different answers |
|---|---|---|
| The list and three products | 4 | 1 |
| 100 API requests | 100 | 1 |

We ran exactly this, and PostgreSQL's own counter agreed: 104 requests, 104 reads of `categories`.

**So the number of queries grows with the visitors, not with the changes.** The menu changes a few times a year. If shoppers open 100,000 pages a day, the database answers the same question 100,000 times a day.

### Is that bad?

Honestly: **for this query, not very.** It reads two rows, and PostgreSQL needed less than 0.1 ms to run it. But each of these questions also:

- **occupies a database connection** for a moment. The app has only 20 of them, and every other query needs one too
- **travels to the database and back**, which usually takes longer than the query itself

Use the three questions from lesson 0:

| Question | Menu |
|---|---|
| Is the same data read again and again? | **Yes**, on every page |
| Is it still slow or expensive? | **Hardly**, it is a cheap query |
| May users see a slightly old value? | **Yes**, a new category can appear a minute later |

In a real project, this alone would be no urgent reason for a cache. We use it because nothing else gets in the way of *seeing* how a cache works. The query where a cache really pays off comes in lesson 7.

## Check your understanding

1. 50 shoppers open 10 pages each. How often does the app ask for the menu?
2. Does an index on `categories` reduce that number?
3. Sam adds a category "Garden". When does Priya see it today?

<details>
<summary>Answers</summary>

1. 50 × 10 = 500 times.
2. No. An index can make each query faster, but the app still asks 500 times. **An index makes a question cheaper; a cache avoids asking it.**
3. On the next page she opens, because every page asks the database. This is the good side of having no cache: nothing is ever old.

</details>

**Next:** in [lesson 2](02-first-in-memory-cache.md) the app remembers the answer. You repeat step 5 and see what happens to the counter.
