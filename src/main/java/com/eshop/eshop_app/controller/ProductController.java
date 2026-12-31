package com.eshop.eshop_app.controller;

import java.net.URI;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.eshop.eshop_app.config.WebConfig;
import com.eshop.eshop_app.dto.CreateProductRequest;
import com.eshop.eshop_app.dto.PagedResult;
import com.eshop.eshop_app.dto.ProductResponse;
import com.eshop.eshop_app.dto.UpdateProductRequest;
import com.eshop.eshop_app.exception.MissingPreconditionException;
import com.eshop.eshop_app.exception.StaleVersionException;
import com.eshop.eshop_app.model.CreateProductCmd;
import com.eshop.eshop_app.model.ProductId;
import com.eshop.eshop_app.model.UpdateProductCmd;
import com.eshop.eshop_app.service.ProductService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * REST API for the product catalog. Errors are returned as problem details. Clients may
 * select a version with the {@code API-Version} header.
 */
@RestController
@RequestMapping(path = "/api/products", version = "1.0+")
public class ProductController {

	private static final Pattern VERSION_ETAG = Pattern.compile("\"(\\d{1,18})\"");

	private final ProductService productService;

	public ProductController(ProductService productService) {
		this.productService = productService;
	}

	/**
	 * {@code GET /api/products?page=0&size=20&sort=name,asc}. Responds {@code 200}, also when
	 * empty, and {@code 400} for an invalid page or size or an unsupported sort property. A
	 * size above 100 is reduced to 100; {@code pageSize} in the response is the size used.
	 */
	@GetMapping
	ResponseEntity<PagedResult<ProductResponse>> findProducts(
			@RequestParam(required = false) @PositiveOrZero Integer page,
			@RequestParam(required = false) @Positive Integer size, Pageable pageable) {
		// page and size are declared only to be validated: Pageable replaces invalid values
		// with its defaults instead of rejecting them.
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noCache())
			.varyBy(WebConfig.API_VERSION_HEADER)
			.body(this.productService.findProducts(pageable));
	}

	/**
	 * {@code GET /api/products?name=Desk lamp}: the products with exactly this name,
	 * case-sensitive. Names are not unique, so the result is a page; paging, sorting and
	 * their errors are the same as without a name. Responds {@code 200}, also when nothing
	 * matches, and {@code 400} for a blank or too long name.
	 */
	@GetMapping(params = "name")
	ResponseEntity<PagedResult<ProductResponse>> findProductsByName(
			@RequestParam @NotBlank @Size(max = 200) String name,
			@RequestParam(required = false) @PositiveOrZero Integer page,
			@RequestParam(required = false) @Positive Integer size, Pageable pageable) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noCache())
			.varyBy(WebConfig.API_VERSION_HEADER)
			.body(this.productService.findProductsByName(name, pageable));
	}

	/**
	 * {@code GET /api/products/{productId}}. Responds {@code 200} with an {@code ETag},
	 * {@code 304} if {@code If-None-Match} still matches, and {@code 404} if unknown.
	 */
	@GetMapping("/{productId}")
	ResponseEntity<ProductResponse> getProduct(@PathVariable ProductId productId) {
		// Spring turns this into a 304 itself when If-None-Match equals the ETag.
		return withETag(ResponseEntity.ok()
			.cacheControl(CacheControl.noCache())
			.varyBy(WebConfig.API_VERSION_HEADER), this.productService.getProduct(productId));
	}

	/**
	 * {@code POST /api/products}. Responds {@code 201} with a {@code Location}, {@code 400}
	 * for invalid input, and {@code 409} for a duplicate SKU.
	 */
	@PostMapping
	ResponseEntity<ProductResponse> createProduct(@RequestBody @Valid CreateProductRequest request) {
		ProductResponse product = this.productService.createProduct(
				new CreateProductCmd(request.sku(), request.name(), request.description(), request.price()));
		URI location = ServletUriComponentsBuilder.fromCurrentRequest()
			.path("/{productId}")
			.buildAndExpand(product.id())
			.toUri();
		return withETag(ResponseEntity.created(location), product);
	}

	/**
	 * {@code PUT /api/products/{productId}}: full replacement. {@code If-Match} is required:
	 * send the {@code ETag}, or {@code *} to overwrite any version on purpose. Responds
	 * {@code 200}, {@code 400} for invalid input, {@code 404} if unknown, {@code 409} for a
	 * duplicate SKU or a concurrent update, {@code 412} if {@code If-Match} is stale, and
	 * {@code 428} if it is missing.
	 */
	@PutMapping("/{productId}")
	ResponseEntity<ProductResponse> updateProduct(@PathVariable ProductId productId,
			@RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
			@RequestBody @Valid UpdateProductRequest request) {
		if (ifMatch == null) {
			throw new MissingPreconditionException("Send the product's ETag in the If-Match header");
		}
		ProductResponse product = this.productService.updateProduct(new UpdateProductCmd(productId, request.sku(),
				request.name(), request.description(), request.price(), expectedVersion(ifMatch)));
		return withETag(ResponseEntity.ok(), product);
	}

	/**
	 * {@code DELETE /api/products/{productId}}. {@code If-Match} is optional. Responds
	 * {@code 204}, {@code 404} if the product is unknown or already deleted, {@code 409} for a
	 * concurrent update, and {@code 412} if {@code If-Match} is stale.
	 */
	@DeleteMapping("/{productId}")
	ResponseEntity<Void> deleteProduct(@PathVariable ProductId productId,
			@RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
		this.productService.deleteProduct(productId, expectedVersion(ifMatch));
		return ResponseEntity.noContent().build();
	}

	private static ResponseEntity<ProductResponse> withETag(ResponseEntity.BodyBuilder response,
			ProductResponse product) {
		return response.eTag("\"" + product.version() + "\"").body(product);
	}

	private static Long expectedVersion(String ifMatch) {
		if (ifMatch == null || ifMatch.strip().equals("*")) {
			return null;
		}
		Matcher matcher = VERSION_ETAG.matcher(ifMatch.strip());
		if (!matcher.matches()) {
			// Anything else cannot be an ETag we issued. Fail rather than ignore it, which would
			// silently drop the protection the client asked for.
			throw new StaleVersionException("If-Match must be the ETag returned for this product");
		}
		return Long.valueOf(matcher.group(1));
	}

}
