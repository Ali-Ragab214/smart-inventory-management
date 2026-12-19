package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.entities.VendorProduct;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface VendorProductRepository extends JpaRepository<VendorProduct, String> {

    Optional<VendorProduct> findByIdAndDeletedFalse(String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT vp FROM VendorProduct vp WHERE vp.id = :id AND vp.deleted = false")
    Optional<VendorProduct> findByIdAndDeletedFalseForUpdate(@Param("id") String id);

    Optional<VendorProduct> findByVendorIdAndProductIdAndDeletedFalse(String vendorId, String productId);

    List<VendorProduct> findAllByVendorIdAndDeletedFalse(String vendorId);

    @Query(value = "SELECT DISTINCT vendor_id FROM vendor_products WHERE product_id = :productId ORDER BY vendor_id", nativeQuery = true)
    List<String> findVendorIdsByProductId(@Param("productId") String productId);

    @Query(value = "SELECT DISTINCT vendor_id FROM vendor_products WHERE product_id = :productId AND deleted = false ORDER BY vendor_id", nativeQuery = true)
    List<String> findLinkedVendorIdsByProductId(@Param("productId") String productId);

    @Query("SELECT vp.id FROM VendorProduct vp WHERE vp.product.id = :productId AND vp.deleted = false ORDER BY vp.id")
    List<String> findIdsByProductIdAndDeletedFalse(@Param("productId") String productId);

    @Query(value = "SELECT vp.id AS \"entryId\", v.id AS \"vendorId\", v.name AS \"vendorName\", "
            + "p.id AS \"productId\", p.name AS \"productName\", p.reference AS \"sku\", "
            + "vp.unit_price AS \"unitPrice\", vp.currency AS \"currency\", vp.min_order_qty AS \"minimumOrderQuantity\", "
            + "vp.lead_time_days AS \"leadTimeDays\", vp.valid_from AS \"validFrom\", vp.valid_to AS \"validTo\", "
            + "vp.active AS \"entryActive\", p.active AS \"productActive\", p.deleted AS \"productDeleted\" "
            + "FROM vendor_products vp JOIN vendors v ON v.id = vp.vendor_id JOIN products p ON p.id = vp.product_id "
            + "WHERE vp.vendor_id = :vendorId AND vp.deleted = false ORDER BY vp.id", nativeQuery = true)
    List<VendorCatalogSourceRow> findCatalogSourceRows(@Param("vendorId") String vendorId);

    @Query(value = "SELECT id FROM vendor_products WHERE vendor_id = :vendorId AND deleted = false ORDER BY id", nativeQuery = true)
    List<String> findCatalogEntryIds(@Param("vendorId") String vendorId);

    @Query(value = "SELECT id FROM vendor_products WHERE id = :id AND deleted = false FOR UPDATE", nativeQuery = true)
    Optional<String> lockCatalogEntry(@Param("id") String id);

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
