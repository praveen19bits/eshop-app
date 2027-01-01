package com.eshop.eshop_app.repository;

import java.util.List;

import com.eshop.eshop_app.dto.BestsellerResponse;
import com.eshop.eshop_app.entity.ProductEntity;
import com.eshop.eshop_app.entity.SaleEntity;
import com.eshop.eshop_app.model.CategoryId;
import com.eshop.eshop_app.model.SaleId;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SaleRepository extends JpaRepository<SaleEntity, SaleId> {

	boolean existsByProduct(ProductEntity product);

	/**
	 * Adds up the sales of every product in the category, most sold first. Expensive: it reads
	 * all sales of the category, even for a short list.
	 */
	@Query("""
			select new com.eshop.eshop_app.dto.BestsellerResponse(p.id.value, p.name, sum(s.quantity))
			from SaleEntity s join s.product p
			where p.category.id = :categoryId
			group by p.id.value, p.name
			order by sum(s.quantity) desc, p.id.value
			""")
	List<BestsellerResponse> findBestsellers(CategoryId categoryId, Limit limit);

}
