package ali.ragab.saas_multi_tennant_app.mappers;

import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.entities.VendorProduct;
import ali.ragab.saas_multi_tennant_app.requests.VendorRequest;
import ali.ragab.saas_multi_tennant_app.responses.VendorPriceHistoryResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorProductResponse;
import ali.ragab.saas_multi_tennant_app.responses.VendorResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class VendorMapperTest {

    private final VendorMapper vendorMapper = new VendorMapper();
    private final VendorProductMapper vendorProductMapper = new VendorProductMapper();

    @Test
    void toEntityDefaultsCurrencyAndActiveWhenOmitted() {
        VendorRequest request = VendorRequest.builder()
                .name("Global Corp")
                .code("GC-01")
                .build();

        Vendor entity = vendorMapper.toEntity(request);

        assertEquals("Global Corp", entity.getName());
        assertEquals("GC-01", entity.getCode());
        assertEquals("USD", entity.getCurrency());
        assertTrue(entity.getActive());
    }

    @Test
    void toResponseMapsAllVendorFields() {
        Vendor vendor = Vendor.builder()
                .id("v-1")
                .name("Global Corp")
                .code("GC-01")
                .email("info@gc.test")
                .phone("555-0100")
                .defaultLeadTimeDays(7)
                .currency("EUR")
                .active(false)
                .notes("Preferred")
                .build();

        VendorResponse response = vendorMapper.toResponse(vendor);

        assertEquals("v-1", response.getId());
        assertEquals("EUR", response.getCurrency());
        assertFalse(response.getActive());
        assertEquals("Preferred", response.getNotes());
    }

    @Test
    void vendorProductMapperMapsCatalogAndPriceHistory() {
        Vendor v = Vendor.builder().id("v-1").name("Acme").build();
        Product p = Product.builder().id("p-1").name("Bolt").reference("SKU-BOLT").build();
        VendorProduct vp = VendorProduct.builder()
                .id("vp-1")
                .vendor(v)
                .product(p)
                .unitPrice(new BigDecimal("3.2500"))
                .currency("USD")
                .leadTimeDays(2)
                .minOrderQty(50)
                .active(true)
                .validFrom(LocalDate.of(2026, 2, 1))
                .validTo(LocalDate.of(2026, 12, 31))
                .build();

        VendorProductResponse cat = vendorProductMapper.toResponse(vp);
        assertEquals("v-1", cat.getVendorId());
        assertEquals("Acme", cat.getVendorName());
        assertEquals("p-1", cat.getProductId());
        assertEquals("SKU-BOLT", cat.getProductReference());
        assertEquals(50, cat.getMinOrderQty());

        VendorPriceHistoryResponse hist = vendorProductMapper.toPriceHistoryResponse(vp);
        assertEquals(new BigDecimal("3.2500"), hist.getListPrice());
        assertTrue(hist.getPoPrices().isEmpty());
    }
}
