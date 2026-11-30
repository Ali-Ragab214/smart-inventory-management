package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.entities.VendorProduct;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface VendorProductRepository extends JpaRepository<VendorProduct, String> {

    Optional<VendorProduct> findByIdAndDeletedFalse(String id);

    Optional<VendorProduct> findByVendorIdAndProductIdAndDeletedFalse(String vendorId, String productId);

    List<VendorProduct> findAllByVendorIdAndDeletedFalse(String vendorId);

    @Query("SELECT vp FROM VendorProduct vp " +
            "WHERE vp.product.id = :productId " +
            "AND vp.active = true " +
            "AND vp.deleted = false " +
            "AND vp.vendor.active = true " +
            "AND vp.vendor.deleted = false " +
            "AND vp.product.active = true " +
            "AND vp.product.deleted = false")
    List<VendorProduct> findActiveByProductId(@Param("productId") String productId);
}
