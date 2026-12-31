package com.eshop.eshop_app.dto;

import java.util.List;
import java.util.function.Function;

import org.springframework.data.domain.Page;

/** Stable JSON shape for paginated collections, independent of Spring Data's {@link Page}. */
public record PagedResult<T>(List<T> data, long totalElements, int pageNumber, int pageSize, int totalPages,
		boolean isFirst, boolean isLast, boolean hasNext, boolean hasPrevious) {

	public static <S, T> PagedResult<T> of(Page<S> page, Function<S, T> mapper) {
		return new PagedResult<>(page.getContent().stream().map(mapper).toList(), page.getTotalElements(),
				page.getNumber(), page.getSize(), page.getTotalPages(), page.isFirst(), page.isLast(),
				page.hasNext(), page.hasPrevious());
	}

}
