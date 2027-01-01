package com.eshop.eshop_app.dto;

import java.util.List;

/** The most sold products of a category, best first. */
public record BestsellerListResponse(CategoryResponse category, List<BestsellerResponse> data) {
}
