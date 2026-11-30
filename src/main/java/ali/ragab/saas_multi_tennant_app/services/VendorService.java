package ali.ragab.saas_multi_tennant_app.services;

import ali.ragab.saas_multi_tennant_app.common.PageResponse;
import ali.ragab.saas_multi_tennant_app.requests.VendorNegotiationProfileRequest;
import ali.ragab.saas_multi_tennant_app.requests.VendorProductRequest;
import ali.ragab.saas_multi_tennant_app.requests.VendorRequest;
import ali.ragab.saas_multi_tennant_app.responses.VendorNegotiationProfileResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorPriceHistoryResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorProductResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorResponse;

import java.util.List;

public interface VendorService {

    VendorResponse create(VendorRequest request);

    VendorResponse update(String id, VendorRequest request);

    VendorResponse findById(String id);

    PageResponse<VendorResponse> findAll(int page, int size, Boolean active);

    void delete(String id);

    List<VendorProductResponse> findVendorProducts(String vendorId);

    VendorProductResponse addVendorProduct(String vendorId, VendorProductRequest request);

    VendorProductResponse updateVendorProduct(String vendorId, String productId, VendorProductRequest request);

    VendorPriceHistoryResponse getPriceHistory(String vendorId, String productId);

    VendorNegotiationProfileResponse upsertNegotiationProfile(String vendorId, VendorNegotiationProfileRequest request);
}
