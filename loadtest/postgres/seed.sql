-- Replaces all products. IDs are the row number padded to 13 digits, so that the
-- test plan can pick a random existing product without reading a file.
\set ON_ERROR_STOP on
TRUNCATE products;
INSERT INTO products (id, sku, name, description, price, version, created_at, updated_at)
SELECT lpad(n::text, 13, '0'),
       'SEED-' || n,
       'Product ' || n,
       'Load test product number ' || n,
       (1 + n % 500) + 0.99,
       0,
       now() - n * interval '1 minute',
       now() - n * interval '1 minute'
FROM generate_series(1, :products) AS n;
ANALYZE products;
SELECT pg_stat_statements_reset() IS NOT NULL AS statistics_reset;
SELECT count(*) AS products FROM products;
