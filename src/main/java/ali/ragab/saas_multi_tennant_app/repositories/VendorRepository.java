package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface VendorRepository extends JpaRepository<Vendor, String> {

    Optional<Vendor> findByIdAndDeletedFalse(String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Vendor v WHERE v.id = :id AND v.deleted = false")
    Optional<Vendor> findByIdAndDeletedFalseForUpdate(@Param("id") String id);

    @Query(value = "SELECT id FROM vendors WHERE id = :id FOR UPDATE", nativeQuery = true)
    Optional<String> lockSourceVendor(@Param("id") String id);

    @Query(value = "SELECT id FROM vendors WHERE deleted = false AND id > COALESCE(:afterId, '') "
            + "ORDER BY id LIMIT :batchSize", nativeQuery = true)
    List<String> findNonDeletedIdsAfter(@Param("afterId") String afterId, @Param("batchSize") int batchSize);

    Optional<Vendor> findByCodeIgnoreCaseAndDeletedFalse(String code);

    Page<Vendor> findAllByDeletedFalse(Pageable pageable);

    Page<Vendor> findAllByActiveAndDeletedFalse(Boolean active, Pageable pageable);

    @Query("SELECT v.id AS id, v.name AS name FROM Vendor v WHERE v.deleted = false")
    List<VendorNameRow> findActiveVendorNames();

    interface VendorNameRow {
        String getId();
        String getName();
    }
}
