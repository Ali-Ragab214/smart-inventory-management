package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class KnowledgeSourceEventLookupService {

    private final VendorProductRepository vendorProductRepository;
    private final PurchaseOrderRepository purchaseOrderRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public List<String> vendorIdsForProduct(final String productId) {
        return vendorProductRepository.findVendorIdsByProductId(productId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public List<String> finalizedPurchaseOrdersForProduct(final String productId) {
        return purchaseOrderRepository.findFinalizedIdsByLineProductId(productId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public List<String> finalizedPurchaseOrdersForVendor(final String vendorId) {
        return purchaseOrderRepository.findFinalizedIdsByVendorId(vendorId);
    }
}
