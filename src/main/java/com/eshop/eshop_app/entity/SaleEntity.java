package com.eshop.eshop_app.entity;

import java.time.Instant;

import com.eshop.eshop_app.model.SaleId;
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
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * A number of items of one product that were sold together, stored in {@code sales}. Simplified:
 * there is no checkout, so only example and test data creates sales. They never change.
 */
// The index has both columns that the bestsellers need, so PostgreSQL can skip the table itself.
@Entity
@Table(name = "sales", indexes = @Index(name = "ix_sales_product_id_quantity", columnList = "product_id, quantity"))
public class SaleEntity {

	@EmbeddedId
	@AttributeOverride(name = "value", column = @Column(name = "id", nullable = false, length = 13))
	private SaleId id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "product_id", nullable = false, foreignKey = @ForeignKey(name = "fk_sales_product"))
	@OnDelete(action = OnDeleteAction.CASCADE)
	private ProductEntity product;

	@Column(name = "quantity", nullable = false)
	private int quantity;

	@Column(name = "sold_at", nullable = false)
	private Instant soldAt;

	protected SaleEntity() {
	}

	public static SaleEntity create(ProductEntity product, int quantity, Instant soldAt) {
		SaleEntity sale = new SaleEntity();
		sale.id = SaleId.generate();
		sale.product = product;
		sale.quantity = quantity;
		sale.soldAt = soldAt;
		return sale;
	}

	public SaleId getId() {
		return this.id;
	}

	public ProductEntity getProduct() {
		return this.product;
	}

	public int getQuantity() {
		return this.quantity;
	}

	public Instant getSoldAt() {
		return this.soldAt;
	}

}
