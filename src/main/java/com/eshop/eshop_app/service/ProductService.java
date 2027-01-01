package com.eshop.eshop_app.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.eshop.eshop_app.config.CacheConfig;
import com.eshop.eshop_app.dto.PagedResult;
import com.eshop.eshop_app.dto.ProductResponse;
import com.eshop.eshop_app.entity.ProductEntity;
import com.eshop.eshop_app.exception.DuplicateSkuException;
import com.eshop.eshop_app.exception.InvalidPageRequestException;
import com.eshop.eshop_app.exception.ResourceNotFoundException;
import com.eshop.eshop_app.exception.StaleVersionException;
import com.eshop.eshop_app.mapper.ProductMapper;
import com.eshop.eshop_app.model.CreateProductCmd;
import com.eshop.eshop_app.model.ProductId;
import com.eshop.eshop_app.model.UpdateProductCmd;
import com.eshop.eshop_app.repository.ProductRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages the product catalog. SKUs are checked for duplicates on every write. Every method that
 * changes or deletes a product must also evict it from {@link CacheConfig#PRODUCTS}.
 */
@Service
public class ProductService {

	private static final Logger log = LoggerFactory.getLogger(ProductService.class);

	private static final Set<String> SORTABLE = Set.of("sku", "name", "price", "createdAt", "updatedAt");

	private final ProductRepository productRepository;

	private final ProductMapper productMapper;

	public ProductService(ProductRepository productRepository, ProductMapper productMapper) {
		this.productRepository = productRepository;
		this.productMapper = productMapper;
	}

	/**
	 * Returns one page of products, newest first unless a sort is given.
	 * @throws InvalidPageRequestException if the sort property is not supported or the page
	 * number is out of range
	 */
	@Transactional(readOnly = true)
	public PagedResult<ProductResponse> findProducts(Pageable pageable) {
		return PagedResult.of(this.productRepository.findAll(toSafePageable(pageable)),
				this.productMapper::toResponse);
	}

	/**
	 * Returns one page of the products with exactly this name, ignoring surrounding spaces.
	 * Newest first unless a sort is given.
	 * @throws InvalidPageRequestException if the sort property is not supported or the page
	 * number is out of range
	 */
	@Transactional(readOnly = true)
	public PagedResult<ProductResponse> findProductsByName(String name, Pageable pageable) {
		// Names are stored stripped, see ProductEntity.
		return PagedResult.of(this.productRepository.findByName(name.strip(), toSafePageable(pageable)),
				this.productMapper::toResponse);
	}

	/**
	 * Returns a single product, possibly from the cache. A change made outside this app, for
	 * example directly in the database, can take until the cache entry expires to show up. Use
	 * {@link #getCurrentProduct} before changing a product.
	 * @throws ResourceNotFoundException if the product does not exist
	 */
	@Cacheable(CacheConfig.PRODUCTS)
	@Transactional(readOnly = true)
	public ProductResponse getProduct(ProductId id) {
		return this.productMapper.toResponse(this.productRepository.getRequired(id));
	}

	/**
	 * Returns a single product, always from the database.
	 * @throws ResourceNotFoundException if the product does not exist
	 */
	@Transactional(readOnly = true)
	public ProductResponse getCurrentProduct(ProductId id) {
		return this.productMapper.toResponse(this.productRepository.getRequired(id));
	}

	/**
	 * Adds a product to the catalog under a newly generated ID.
	 * @throws DuplicateSkuException if another product already uses the SKU
	 */
	@Transactional
	public ProductResponse createProduct(CreateProductCmd cmd) {
		ProductResponse product = save(
				ProductEntity.create(cmd.sku(), cmd.name(), cmd.description(), cmd.price()));
		log.info("Product created: id={}", product.id());
		return product;
	}

	/**
	 * Replaces all editable fields of a product.
	 * @throws ResourceNotFoundException if the product does not exist
	 * @throws StaleVersionException if an expected version is given and is not current
	 * @throws DuplicateSkuException if another product already uses the new SKU
	 */
	@CacheEvict(cacheNames = CacheConfig.PRODUCTS, key = "#cmd.id()")
	@Transactional
	public ProductResponse updateProduct(UpdateProductCmd cmd) {
		ProductEntity product = this.productRepository.getRequired(cmd.id());
		requireVersion(product, cmd.expectedVersion());
		product.replaceDetails(cmd.sku(), cmd.name(), cmd.description(), cmd.price());
		ProductResponse updated = save(product);
		log.info("Product updated: id={}", updated.id());
		return updated;
	}

	/**
	 * Changes only the price of a product.
	 * @param expectedVersion the version the user last saw
	 * @throws ResourceNotFoundException if the product does not exist
	 * @throws StaleVersionException if the expected version is not current
	 */
	@CacheEvict(cacheNames = CacheConfig.PRODUCTS, key = "#id")
	@Transactional
	public ProductResponse changePrice(ProductId id, BigDecimal price, long expectedVersion) {
		ProductEntity product = this.productRepository.getRequired(id);
		requireVersion(product, expectedVersion);
		product.replaceDetails(product.getSku(), product.getName(), product.getDescription(), price);
		ProductResponse updated = this.productMapper.toResponse(this.productRepository.saveAndFlush(product));
		log.info("Product price changed: id={}", updated.id());
		return updated;
	}

	/**
	 * Permanently removes a product.
	 * @param expectedVersion the version the client last read, or {@code null} to delete
	 * whatever version is current
	 * @throws ResourceNotFoundException if the product does not exist
	 * @throws StaleVersionException if an expected version is given and is not current
	 */
	@CacheEvict(cacheNames = CacheConfig.PRODUCTS, key = "#id")
	@Transactional
	public void deleteProduct(ProductId id, Long expectedVersion) {
		ProductEntity product = this.productRepository.getRequired(id);
		requireVersion(product, expectedVersion);
		this.productRepository.delete(product);
		log.info("Product deleted: id={}", id.value());
	}

	private static void requireVersion(ProductEntity product, Long expectedVersion) {
		if (expectedVersion != null && !expectedVersion.equals(product.getVersion())) {
			throw new StaleVersionException("The product has changed since it was read; reload it and try again");
		}
	}

	private ProductResponse save(ProductEntity product) {
		try {
			// Catches most duplicates; the unique constraint catches concurrent ones. On an
			// update this query flushes the change first, so it can hit the constraint too.
			if (this.productRepository.existsBySkuAndIdNot(product.getSku(), product.getId())) {
				throw new DuplicateSkuException(product.getSku());
			}
			// Flush now so the new version and timestamps are in the response.
			return this.productMapper.toResponse(this.productRepository.saveAndFlush(product));
		}
		catch (DataIntegrityViolationException ex) {
			if (ex.getCause() instanceof ConstraintViolationException violation
					&& ProductEntity.SKU_CONSTRAINT.equalsIgnoreCase(violation.getConstraintName())) {
				throw new DuplicateSkuException(product.getSku());
			}
			throw ex;
		}
	}

	private static Pageable toSafePageable(Pageable pageable) {
		// JPA takes the row offset as an int.
		if (pageable.getOffset() > Integer.MAX_VALUE) {
			throw new InvalidPageRequestException("Page number is too large");
		}
		List<Sort.Order> orders = new ArrayList<>();
		for (Sort.Order order : pageable.getSort()) {
			if (!SORTABLE.contains(order.getProperty())) {
				throw new InvalidPageRequestException("Cannot sort by '" + order.getProperty() + "'; supported: "
						+ SORTABLE.stream().sorted().toList());
			}
			orders.add(new Sort.Order(order.getDirection(), order.getProperty()));
		}
		if (orders.isEmpty()) {
			orders.add(Sort.Order.desc("createdAt"));
		}
		// Tie-breaker: without a unique last key, equal rows can repeat or vanish across pages.
		orders.add(Sort.Order.asc("id.value"));
		return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(orders));
	}

}
