package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.entities.DemandForecast;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DemandForecastRepository extends JpaRepository<DemandForecast, String> {

    @Query("""
            SELECT f FROM DemandForecast f
            JOIN FETCH f.product p
            WHERE f.product.id = :productId
              AND f.deleted = false
            ORDER BY f.generatedAt DESC, f.id DESC
            """)
    List<DemandForecast> findByProductIdOrderByGeneratedAtDesc(@Param("productId") String productId, Pageable pageable);

    default Optional<DemandForecast> findLatestByProductId(final String productId) {
        final List<DemandForecast> rows = findByProductIdOrderByGeneratedAtDesc(
                productId, Pageable.ofSize(1));
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    @Query(value = """
            SELECT f FROM DemandForecast f
            JOIN FETCH f.product p
            WHERE f.deleted = false
              AND (:productId IS NULL OR p.id = :productId)
            ORDER BY f.generatedAt DESC, f.id DESC
            """,
            countQuery = """
            SELECT COUNT(f) FROM DemandForecast f
            WHERE f.deleted = false
              AND (:productId IS NULL OR f.product.id = :productId)
            """)
    Page<DemandForecast> findAllFiltered(@Param("productId") String productId, Pageable pageable);

    @Query(value = """
            SELECT f.* FROM demand_forecasts f
            JOIN products p ON p.id = f.product_id AND p.deleted = false
            INNER JOIN (
                SELECT product_id, MAX(generated_at) AS max_generated_at
                FROM demand_forecasts
                WHERE deleted = false
                  AND (:productId IS NULL OR product_id = :productId)
                GROUP BY product_id
            ) latest ON latest.product_id = f.product_id AND latest.max_generated_at = f.generated_at
            WHERE f.deleted = false
              AND (:productId IS NULL OR f.product_id = :productId)
              AND f.id = (
                  SELECT f2.id FROM demand_forecasts f2
                  WHERE f2.product_id = f.product_id
                    AND f2.generated_at = f.generated_at
                    AND f2.deleted = false
                  ORDER BY f2.id DESC
                  LIMIT 1
              )
            ORDER BY f.generated_at DESC, f.id DESC
            """,
            countQuery = """
            SELECT COUNT(DISTINCT f.product_id) FROM demand_forecasts f
            JOIN products p ON p.id = f.product_id AND p.deleted = false
            WHERE f.deleted = false
              AND (:productId IS NULL OR f.product_id = :productId)
            """,
            nativeQuery = true)
    Page<DemandForecast> findLatestPerProduct(@Param("productId") String productId, Pageable pageable);
}
