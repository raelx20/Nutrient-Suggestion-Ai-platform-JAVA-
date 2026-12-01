package com.vitaledge.repository;

import com.vitaledge.domain.product.AgeGroupEnum;
import com.vitaledge.domain.product.Product;
import com.vitaledge.domain.product.ProductCategoryEnum;
import com.vitaledge.domain.product.ProductStatusEnum;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<Product, UUID> {

    Optional<Product> findByIdAndStatus(UUID id, ProductStatusEnum status);

    /**
     * D-19d: bounded, deterministic fetch of active products ordered by name then id.
     * Used by RecommendationService.generate instead of findByStatus (which performs
     * an unbounded fetch with no ordering). The Pageable carries the page size cap.
     */
    @Query("SELECT p FROM Product p WHERE p.status = :status ORDER BY p.name, p.id")
    List<Product> findActivePage(@Param("status") ProductStatusEnum status, Pageable pageable);

    /**
     * D-27: category/age-group filtering happens in SQL <em>before</em> pagination,
     * so a requested page of N matching products is actually full whenever enough
     * matches exist. Pre-M8 this query paginated the unfiltered active set and the
     * service filtered each page in memory, which silently dropped matches living
     * on other pages of the unfiltered set (hidden while the catalog had only 10
     * products at the default page size of 20).
     *
     * <p>Results are ordered by name then id so pages are deterministic. A null
     * {@code category} or {@code ageGroup} disables that filter. Products in the
     * {@code all} age group always match an age-group filter, preserving the
     * pre-M8 {@code matchesAgeGroup} semantics (including the pre-M8 behaviour for
     * an unknown filter value, which the service maps to {@code all} itself).</p>
     */
    @Query("SELECT p FROM Product p WHERE p.status = :status "
            + "AND (LOWER(p.name) LIKE LOWER(CONCAT('%', :query, '%')) OR :query = '') "
            + "AND (:category IS NULL OR p.category = :category) "
            + "AND (:ageGroup IS NULL OR p.ageGroup = :ageGroup "
            + "     OR p.ageGroup = com.vitaledge.domain.product.AgeGroupEnum.all) "
            + "ORDER BY p.name, p.id")
    List<Product> search(@Param("status") ProductStatusEnum status,
                         @Param("query") String query,
                         @Param("category") ProductCategoryEnum category,
                         @Param("ageGroup") AgeGroupEnum ageGroup,
                         Pageable pageable);
}