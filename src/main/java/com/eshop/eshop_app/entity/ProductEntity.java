package com.eshop.eshop_app.entity;

import java.math.BigDecimal;
import java.math.RoundingMode;

import com.eshop.eshop_app.model.ProductId;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * A catalog product, stored in {@code products}. The database guarantees that
 * SKUs are unique. Prices are in the shop's single currency.
 */
@Entity
@Table(name = "products",
		uniqueConstraints = @UniqueConstraint(name = ProductEntity.SKU_CONSTRAINT, columnNames = "sku"),
		indexes = { @Index(name = "ix_products_name", columnList = "name"),
				@Index(name = "ix_products_category_id", columnList = "category_id") })
public class ProductEntity extends BaseEntity {

	public static final String SKU_CONSTRAINT = "uk_products_sku";

	@EmbeddedId
	@AttributeOverride(name = "value", column = @Column(name = "id", nullable = false, length = 13))
	private ProductId id;

	@Column(name = "sku", nullable = false, length = 64)
	private String sku;

	@Column(name = "name", nullable = false, length = 200)
	private String name;

	@Column(name = "description", length = 2000)
	private String description;

	@Column(name = "price", nullable = false, precision = 12, scale = 2)
	private BigDecimal price;

	/** Optional, and so far only set by example and test data. Used to find the bestsellers. */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "category_id", foreignKey = @ForeignKey(name = "fk_products_category"))
	private CategoryEntity category;

	protected ProductEntity() {
	}

	public static ProductEntity create(String sku, String name, String description, BigDecimal price) {
		ProductEntity product = new ProductEntity();
		product.id = ProductId.generate();
		product.replaceDetails(sku, name, description, price);
		return product;
	}

	/** Replaces every editable field; a {@code null} description clears it. */
	public void replaceDetails(String sku, String name, String description, BigDecimal price) {
		this.sku = sku.strip();
		this.name = name.strip();
		this.description = description;
		// Match the column scale so responses show 10.00 both before and after a reload.
		// UNNECESSARY throws instead of silently rounding a price.
		this.price = price.setScale(2, RoundingMode.UNNECESSARY);
	}

	public ProductId getId() {
		return this.id;
	}

	public String getSku() {
		return this.sku;
	}

	public String getName() {
		return this.name;
	}

	public String getDescription() {
		return this.description;
	}

	public BigDecimal getPrice() {
		return this.price;
	}

	public CategoryEntity getCategory() {
		return this.category;
	}

}
