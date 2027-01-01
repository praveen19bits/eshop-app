package com.eshop.eshop_app.dto;

/**
 * One product in a bestseller list. Has no price on purpose: the list is cached for minutes, and
 * an old price would contradict the product page.
 * @param sold number of items sold
 */
public record BestsellerResponse(String productId, String name, long sold) {
}
