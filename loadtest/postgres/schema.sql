-- Runs once, when the database volume is created. The app only validates the schema
-- (profile "prod"): several replicas creating it at the same time would collide.
-- Keep in step with ProductEntity.
CREATE EXTENSION IF NOT EXISTS pg_stat_statements;

CREATE TABLE products (
    id          varchar(13)    PRIMARY KEY,
    sku         varchar(64)    NOT NULL,
    name        varchar(200)   NOT NULL,
    description varchar(2000),
    price       numeric(12, 2) NOT NULL,
    version     bigint         NOT NULL,
    created_at  timestamp(6) with time zone NOT NULL,
    updated_at  timestamp(6) with time zone NOT NULL,
    CONSTRAINT uk_products_sku UNIQUE (sku)
);

-- For GET /api/products?name=..., see "Search by name" in ../README.md.
CREATE INDEX ix_products_name ON products (name);

-- Keep in step with CategoryEntity.
CREATE TABLE categories (
    id         varchar(13)  PRIMARY KEY,
    name       varchar(100) NOT NULL,
    version    bigint       NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT uk_categories_name UNIQUE (name)
);
