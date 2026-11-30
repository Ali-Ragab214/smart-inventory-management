package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface

VendorRepository extends JpaRepository<Vendor, String> {

    Optional<Vendor> findByIdAndDeletedFalse(String id);

    Optional<Vendor> findByCodeIgnoreCaseAndDeletedFalse(String code);

    Page<Vendor> findAllByDeletedFalse(Pageable pageable);

    Page<Vendor> findAllByActiveAndDeletedFalse(Boolean active, Pageable pageable);
}
