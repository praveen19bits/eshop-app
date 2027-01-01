-- Replaces all products, categories and sales. IDs are the row number padded to 13 digits, so that the
-- test plan can pick a random existing product or category without reading a file.
\set ON_ERROR_STOP on
TRUNCATE sales, products, categories;
INSERT INTO categories (id, name, version, created_at, updated_at)
SELECT lpad(n::text, 13, '0'), 'Category ' || n, 0, now(), now()
FROM generate_series(1, 10) AS n;
INSERT INTO products (id, sku, name, description, price, category_id, version, created_at, updated_at)
SELECT lpad(n::text, 13, '0'),
       'SEED-' || n,
       'Product ' || n,
       'Load test product number ' || n,
       (1 + n % 500) + 0.99,
       lpad((1 + n % 10)::text, 13, '0'),
       0,
       now() - n * interval '1 minute',
       now() - n * interval '1 minute'
FROM generate_series(1, :products) AS n;
-- Every product gets about the same number of sales, with 1 to 5 items each.
INSERT INTO sales (id, product_id, quantity, sold_at)
SELECT lpad(n::text, 13, '0'),
       lpad((1 + n % :products)::text, 13, '0'),
       1 + (n % :products)::bigint * (n / :products + 1) % 5,
       now() - n * interval '1 second'
FROM generate_series(1, :sales) AS n;
-- Also marks the rows as visible to everyone, which lets PostgreSQL read only the index.
VACUUM ANALYZE products, categories, sales;
SELECT pg_stat_statements_reset() IS NOT NULL AS statistics_reset;
SELECT (SELECT count(*) FROM products) AS products, (SELECT count(*) FROM sales) AS sales;
