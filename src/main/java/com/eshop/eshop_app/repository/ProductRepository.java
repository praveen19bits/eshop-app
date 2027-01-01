package com.eshop.eshop_app.repository;

import java.util.Optional;

import com.eshop.eshop_app.entity.ProductEntity;
import com.eshop.eshop_app.exception.ResourceNotFoundException;
import com.eshop.eshop_app.model.ProductId;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.NativeQuery;

public interface ProductRepository extends JpaRepository<ProductEntity, ProductId> {

	/** Exact, case-sensitive match, served by the index {@code ix_products_name}. */
	Page<ProductEntity> findByName(String name, Pageable pageable);

	Optional<ProductEntity> findBySku(String sku);

	/**
	 * Puts a product into a category, unless it has one or one of the two doesn't exist. Keeps the
	 * version, because no response shows the category: cached products stay correct.
	 */
	@Modifying
	@NativeQuery("""
			update products set category_id = (select id from categories where name = :categoryName)
			where sku = :sku and category_id is null
			""")
	int assignCategoryIfMissing(String sku, String categoryName);

	/** Tells whether a product other than {@code id} uses the SKU. */
	boolean existsBySkuAndIdNot(String sku, ProductId id);

	/**
	 * Loads a product that is expected to exist.
	 * @throws ResourceNotFoundException if no product has this ID
	 */
	default ProductEntity getRequired(ProductId id) {
		return findById(id)
			.orElseThrow(() -> new ResourceNotFoundException("Product '" + id.value() + "' not found"));
	}

}
