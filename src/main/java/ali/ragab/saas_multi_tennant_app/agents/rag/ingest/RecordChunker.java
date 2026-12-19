package ali.ragab.saas_multi_tennant_app.agents.rag.ingest;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;

@Component
@RequiredArgsConstructor
public class RecordChunker {

    private final TokenEstimator tokenEstimator;

    public ChunkResult vendorCatalog(final VendorCatalogRecord record, final int chunkIndex) {
        require(record, KnowledgeSourceType.VENDOR_CATALOG);
        final String content = lines(
                line("Vendor", record.vendorName()),
                line("Product", record.productName()),
                line("SKU", record.sku()),
                line("Vendor price", money(record.unitPrice(), record.currency())),
                line("Currency", record.currency()),
                line("Minimum order quantity", record.minimumOrderQuantity()),
                line("Lead time days", record.leadTimeDays()),
                line("Valid from", record.validFrom()),
                line("Valid to", record.validTo()),
                line("Catalog entry active", record.active()),
                line("Product active", record.productActive()),
                line("Product deleted", record.productDeleted())
        );
        return result(content, chunkIndex, KnowledgeSourceType.VENDOR_CATALOG,
                record.vendorId(), record.sku(), record.validFrom());
    }

    public ChunkResult purchaseOrderPrice(final PurchaseOrderPriceRecord record, final int chunkIndex) {
        require(record, KnowledgeSourceType.PURCHASE_ORDER_PRICE);
        final String content = lines(
                line("Purchase order", record.purchaseOrderReference()),
                line("Vendor", record.vendorName()),
                line("Product", record.productName()),
                line("SKU", record.sku()),
                line("Quantity", record.quantity()),
                line("Unit price", money(record.unitPrice(), record.currency())),
                line("Currency", record.currency()),
                line("Finalized date", record.finalizedDate())
        );
        return result(content, chunkIndex, KnowledgeSourceType.PURCHASE_ORDER_PRICE,
                record.vendorId(), record.sku(), record.finalizedDate());
    }

    public ChunkResult stockReport(final StockReportRecord record, final int chunkIndex) {
        require(record, KnowledgeSourceType.STOCK_REPORT);
        final String content = lines(
                line("Product", record.productName()),
                line("SKU", record.sku()),
                line("Unit", record.unitOfMeasure()),
                line("On hand", record.currentQuantity()),
                line("Reserved", record.reservedQuantity()),
                line("Reorder level", record.reorderLevel()),
                line("Active", record.active()),
                line("Week starting", record.reportDate()),
                line("Reporting period", record.reportingPeriod())
        );
        return result(content, chunkIndex, KnowledgeSourceType.STOCK_REPORT,
                null, record.sku(), record.reportDate());
    }

    private ChunkResult result(
            final String content,
            final int chunkIndex,
            final KnowledgeSourceType sourceType,
            final String vendorId,
            final String sku,
            final LocalDate documentDate) {
        if (chunkIndex < 0) {
            throw new InvalidRequestException("Chunk index must not be negative");
        }
        return new ChunkResult(content, chunkIndex, tokenEstimator.estimate(content), sourceType, vendorId, sku, documentDate);
    }

    private void require(final Object record, final KnowledgeSourceType sourceType) {
        if (record == null) {
            throw new InvalidRequestException(sourceType + " record is required");
        }
    }

    private String lines(final String... lines) {
        final StringBuilder content = new StringBuilder();
        for (final String line : lines) {
            if (line == null) {
                continue;
            }
            if (!content.isEmpty()) {
                content.append('\n');
            }
            content.append(line);
        }
        if (content.isEmpty()) {
            throw new InvalidRequestException("Record has no usable fields for chunking");
        }
        return content.toString();
    }

    private String line(final String label, final Object value) {
        if (value == null || value.toString().isBlank()) {
            return null;
        }
        return label + ": " + value;
    }

    private String money(final BigDecimal amount, final String currency) {
        if (amount == null) {
            return null;
        }
        return currency == null || currency.isBlank() ? amount.toPlainString() : amount.toPlainString() + " " + currency;
    }

    public record VendorCatalogRecord(
            String vendorId,
            String vendorName,
            String productName,
            String sku,
            BigDecimal unitPrice,
            String currency,
            Integer minimumOrderQuantity,
            Integer leadTimeDays,
            LocalDate validFrom,
            LocalDate validTo,
            Boolean active,
            Boolean productActive,
            Boolean productDeleted
    ) {
    }

    public record PurchaseOrderPriceRecord(
            String vendorId,
            String purchaseOrderReference,
            String vendorName,
            String productName,
            String sku,
            Integer quantity,
            BigDecimal unitPrice,
            String currency,
            LocalDate finalizedDate
    ) {
    }

    public record StockReportRecord(
            String productName,
            String sku,
            String unitOfMeasure,
            Integer currentQuantity,
            Integer reservedQuantity,
            Integer reorderLevel,
            Boolean active,
            LocalDate reportDate,
            String reportingPeriod
    ) {
    }
}
