package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.entities.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Optional;
import java.util.List;

public interface ProductRepository extends JpaRepository<Product, String> {
    Optional<Product> findByReferenceIgnoreCaseAndDeletedFalse(String reference);
    Optional<Product> findByIdAndDeletedFalse(String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Product p WHERE p.id = :id AND p.deleted = false")
    Optional<Product> findByIdAndDeletedFalseForUpdate(@Param("id") String id);

    @Query(value = "SELECT id FROM products WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<String> lockSourceProduct(@Param("id") String id);

    @Query(value = "SELECT id FROM products WHERE deleted = false AND id > COALESCE(:afterId, '') "
            + "ORDER BY id LIMIT :batchSize", nativeQuery = true)
    List<String> findNonDeletedIdsAfter(@Param("afterId") String afterId, @Param("batchSize") int batchSize);

    Page<Product> findAllByDeletedFalse(Pageable pageable);
    @Query("""
            select p from Product p
            where p.deleted = false
              and (lower(p.name) like lower(concat('%', :search, '%'))
                   or lower(p.reference) like lower(concat('%', :search, '%')))
            """)
    Page<Product> searchActiveProducts(@Param("search") String search, Pageable pageable);
    // Detach the products before soft-deleting the category so the FK is not violated.
    // Native SQL is required: the HQL association assignment renders as "set id = null".
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE products SET category_id = NULL WHERE category_id = :categoryId", nativeQuery = true)
    int detachFromCategory(@Param("categoryId") String categoryId);
}
