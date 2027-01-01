-- Runs once, when the database volume is created. The app only validates the schema
-- (profile "prod"): several replicas creating it at the same time would collide.
CREATE EXTENSION IF NOT EXISTS pg_stat_statements;

-- Keep in step with CategoryEntity.
CREATE TABLE categories (
    id         varchar(13)  PRIMARY KEY,
    name       varchar(100) NOT NULL,
    version    bigint       NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT uk_categories_name UNIQUE (name)
);

-- Keep in step with ProductEntity.
CREATE TABLE products (
    id          varchar(13)    PRIMARY KEY,
    sku         varchar(64)    NOT NULL,
    name        varchar(200)   NOT NULL,
    description varchar(2000),
    price       numeric(12, 2) NOT NULL,
    category_id varchar(13),
    version     bigint         NOT NULL,
    created_at  timestamp(6) with time zone NOT NULL,
    updated_at  timestamp(6) with time zone NOT NULL,
    CONSTRAINT uk_products_sku UNIQUE (sku),
    CONSTRAINT fk_products_category FOREIGN KEY (category_id) REFERENCES categories
);

-- For GET /api/products?name=..., see "Search by name" in ../README.md.
CREATE INDEX ix_products_name ON products (name);
CREATE INDEX ix_products_category_id ON products (category_id);

-- Keep in step with SaleEntity.
CREATE TABLE sales (
    id         varchar(13) PRIMARY KEY,
    product_id varchar(13) NOT NULL,
    quantity   integer     NOT NULL,
    sold_at    timestamp(6) with time zone NOT NULL,
    CONSTRAINT fk_sales_product FOREIGN KEY (product_id) REFERENCES products ON DELETE CASCADE
);

-- For the bestsellers. With both columns, PostgreSQL can skip the table itself.
CREATE INDEX ix_sales_product_id_quantity ON sales (product_id, quantity);
