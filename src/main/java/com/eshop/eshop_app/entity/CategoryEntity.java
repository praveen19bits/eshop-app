package com.eshop.eshop_app.entity;

import com.eshop.eshop_app.model.CategoryId;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** A group of products in the shop's menu, stored in {@code categories}. Names are unique. */
@Entity
@Table(name = "categories",
		uniqueConstraints = @UniqueConstraint(name = "uk_categories_name", columnNames = "name"))
public class CategoryEntity extends BaseEntity {

	@EmbeddedId
	@AttributeOverride(name = "value", column = @Column(name = "id", nullable = false, length = 13))
	private CategoryId id;

	@Column(name = "name", nullable = false, length = 100)
	private String name;

	protected CategoryEntity() {
	}

	public static CategoryEntity create(String name) {
		CategoryEntity category = new CategoryEntity();
		category.id = CategoryId.generate();
		category.name = name.strip();
		return category;
	}

	public CategoryId getId() {
		return this.id;
	}

	public String getName() {
		return this.name;
	}

}
