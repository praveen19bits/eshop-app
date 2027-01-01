package com.eshop.eshop_app.dto;

import java.util.List;

/** All categories. An object rather than a bare array, so that fields can be added later. */
public record CategoryListResponse(List<CategoryResponse> data) {
}
