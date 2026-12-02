package ali.ragab.saas_multi_tennant_app.mappers;

import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrder;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderLine;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderSource;
import ali.ragab.saas_multi_tennant_app.entities.PurchaseOrderStatus;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderResponse;
import ali.ragab.saas_multi_tennant_app.responses.PurchaseOrderSummaryResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PurchaseOrderMapperTest {

    private final PurchaseOrderMapper mapper = new PurchaseOrderMapper();

    @Test
    @DisplayName("Maps PurchaseOrder and lines to PurchaseOrderResponse")
    void toResponseMapsAllFields() {
        final Vendor vendor = Vendor.builder().id("v-1").name("Acme").code("V-ACME").build();
        final Product product = Product.builder().id("p-1").name("Widget").reference("SKU-1").build();
        final PurchaseOrder po = PurchaseOrder.builder()
                .id("po-1")
                .reference("PO-2026-000001")
                .vendor(vendor)
                .status(PurchaseOrderStatus.DRAFT)
                .source(PurchaseOrderSource.MANUAL)
                .currency("USD")
                .subtotal(new BigDecimal("100.00"))
                .total(new BigDecimal("100.00"))
                .reasoning("Restock low inventory")
                .version(0L)
                .build();
        final PurchaseOrderLine line = PurchaseOrderLine.builder()
                .id("pol-1")
                .purchaseOrder(po)
                .product(product)
                .quantity(10)
                .unitPrice(new BigDecimal("10.0000"))
                .lineTotal(new BigDecimal("100.00"))
                .receivedQuantity(0)
                .build();
        po.setLines(List.of(line));

        final PurchaseOrderResponse response = mapper.toResponse(po);

        assertEquals("po-1", response.getId());
        assertEquals("PO-2026-000001", response.getReference());
        assertEquals("v-1", response.getVendorId());
        assertEquals("Acme", response.getVendorName());
        assertEquals("V-ACME", response.getVendorCode());
        assertEquals(PurchaseOrderStatus.DRAFT, response.getStatus());
        assertEquals("Restock low inventory", response.getReasoning());
        assertEquals(1, response.getLines().size());
        assertEquals("SKU-1", response.getLines().get(0).getProductReference());
        assertEquals(new BigDecimal("100.00"), response.getLines().get(0).getLineTotal());
    }

    @Test
    @DisplayName("Maps PurchaseOrder to PurchaseOrderSummaryResponse with lineCount")
    void toSummaryResponseMapsLineCount() {
        final Vendor vendor = Vendor.builder().id("v-1").name("Acme").build();
        final PurchaseOrder po = PurchaseOrder.builder()
                .id("po-1")
                .reference("PO-2026-000002")
                .vendor(vendor)
                .status(PurchaseOrderStatus.APPROVED)
                .source(PurchaseOrderSource.AGENT)
                .currency("EUR")
                .total(new BigDecimal("250.00"))
                .lines(List.of(new PurchaseOrderLine(), new PurchaseOrderLine()))
                .build();

        final PurchaseOrderSummaryResponse summary = mapper.toSummaryResponse(po);

        assertEquals("po-1", summary.getId());
        assertEquals("PO-2026-000002", summary.getReference());
        assertEquals(2, summary.getLineCount());
        assertEquals(PurchaseOrderSource.AGENT, summary.getSource());
    }
}
