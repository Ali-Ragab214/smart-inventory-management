package ali.ragab.saas_multi_tennant_app.agents.rag.ingest;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecordChunkerTest {

    private final RecordChunker chunker = new RecordChunker(new TokenEstimator());

    @Test
    @DisplayName("Vendor catalog record formats one chunk with vendor/SKU/date metadata")
    void vendorCatalogProducesTemplatedChunk() {
        final LocalDate validFrom = LocalDate.of(2026, 1, 1);
        final ChunkResult result = chunker.vendorCatalog(new RecordChunker.VendorCatalogRecord(
                "v-1", "Acme Supply", "Steel Bolt", "SKU-118",
                new BigDecimal("12.5000"), "USD", 10, 5,
                validFrom, LocalDate.of(2026, 12, 31), true, true, false), 0);

        assertEquals(KnowledgeSourceType.VENDOR_CATALOG, result.sourceType());
        assertEquals(0, result.chunkIndex());
        assertEquals("v-1", result.vendorId());
        assertEquals("SKU-118", result.sku());
        assertEquals(validFrom, result.documentDate());
        assertTrue(result.content().contains("Vendor: Acme Supply"));
        assertTrue(result.content().contains("SKU: SKU-118"));
        assertTrue(result.content().contains("Vendor price: 12.5000 USD"));
        assertTrue(result.content().contains("Minimum order quantity: 10"));
        assertTrue(result.content().contains("Lead time days: 5"));
    }

    @Test
    @DisplayName("Purchase order price record formats one chunk with reference, vendor, SKU, qty, price")
    void purchaseOrderPriceProducesTemplatedChunk() {
        final LocalDate finalizedDate = LocalDate.of(2026, 3, 10);
        final ChunkResult result = chunker.purchaseOrderPrice(new RecordChunker.PurchaseOrderPriceRecord(
                "v-2", "PO-2026-000042", "Global Parts", "Bearing", "SKU-204",
                25, new BigDecimal("8.7500"), "EUR", finalizedDate), 2);

        assertEquals(KnowledgeSourceType.PURCHASE_ORDER_PRICE, result.sourceType());
        assertEquals(2, result.chunkIndex());
        assertEquals("v-2", result.vendorId());
        assertEquals("SKU-204", result.sku());
        assertEquals(finalizedDate, result.documentDate());
        assertTrue(result.content().contains("Purchase order: PO-2026-000042"));
        assertTrue(result.content().contains("Quantity: 25"));
        assertTrue(result.content().contains("Unit price: 8.7500 EUR"));
        assertTrue(result.content().contains("Finalized date: 2026-03-10"));
    }

    @Test
    @DisplayName("Stock report record formats one chunk with null vendorId and ISO week period")
    void stockReportProducesTemplatedChunk() {
        final LocalDate weekStart = LocalDate.of(2026, 12, 14);
        final ChunkResult result = chunker.stockReport(new RecordChunker.StockReportRecord(
                "Valve", "SKU-300", "UNIT", 15, 3, 10, true, weekStart, "2026-W51"), 0);

        assertEquals(KnowledgeSourceType.STOCK_REPORT, result.sourceType());
        assertNull(result.vendorId());
        assertEquals("SKU-300", result.sku());
        assertEquals(weekStart, result.documentDate());
        assertTrue(result.content().contains("On hand: 15"));
        assertTrue(result.content().contains("Reserved: 3"));
        assertTrue(result.content().contains("Reorder level: 10"));
        assertTrue(result.content().contains("Reporting period: 2026-W51"));
    }

    @Test
    @DisplayName("Null records and negative chunk indexes are rejected")
    void rejectsNullRecordsAndNegativeIndex() {
        assertThrows(InvalidRequestException.class, () -> chunker.vendorCatalog(null, 0));
        assertThrows(InvalidRequestException.class, () -> chunker.purchaseOrderPrice(null, 0));
        assertThrows(InvalidRequestException.class, () -> chunker.stockReport(null, 0));
        assertThrows(InvalidRequestException.class, () -> chunker.stockReport(
                new RecordChunker.StockReportRecord("Valve", "SKU-1", "UNIT", 1, 0, 1, true, null, "2026-W51"), -1));
    }
}
