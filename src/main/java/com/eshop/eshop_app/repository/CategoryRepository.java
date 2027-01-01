package com.eshop.eshop_app.repository;

import java.util.List;

import com.eshop.eshop_app.entity.CategoryEntity;
import com.eshop.eshop_app.model.CategoryId;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRepository extends JpaRepository<CategoryEntity, CategoryId> {

	List<CategoryEntity> findAllByOrderByName();

	boolean existsByName(String name);

}
