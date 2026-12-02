package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrder;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;

public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, String>, JpaSpecificationExecutor<PurchaseOrder> {

    @EntityGraph(attributePaths = {"vendor", "lines", "lines.product"})
    Optional<PurchaseOrder> findByIdAndDeletedFalse(String id);

    Optional<PurchaseOrder> findByReferenceAndDeletedFalse(String reference);
}
