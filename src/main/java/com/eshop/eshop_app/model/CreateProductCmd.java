package com.eshop.eshop_app.model;

import java.math.BigDecimal;

public record CreateProductCmd(String sku, String name, String description, BigDecimal price) {
}
