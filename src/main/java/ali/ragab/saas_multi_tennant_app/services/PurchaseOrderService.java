package ali.ragab.saas_multi_tennant_app.services;

import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderSource;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import ali.ragab.saas_multi_tennant_app.requests.NegotiatePurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.requests.PurchaseOrderRequest;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderActionResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderPriceHistoryResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderSummaryResponse;

public interface PurchaseOrderService {

    PageResponse<PurchaseOrderSummaryResponse> findAll(PurchaseOrderStatus status, String vendorId, int page, int size);

    PurchaseOrderResponse findById(String id);

    PurchaseOrderResponse create(PurchaseOrderRequest request);

    PurchaseOrderResponse create(PurchaseOrderRequest request, PurchaseOrderSource source);

    PurchaseOrderActionResponse submitForApproval(String id);

    PurchaseOrderResponse approve(String id, String approvalId);

    PurchaseOrderResponse rejectApproval(String id, String reason);

    PurchaseOrderActionResponse startNegotiation(String id, NegotiatePurchaseOrderRequest request);

    PurchaseOrderResponse finalize(String id);

    PurchaseOrderResponse cancel(String id, String reason);

    PurchaseOrderPriceHistoryResponse getPriceHistory(String id);
}
