package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.ChunkResult;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.RecordChunker;
import ali.ragab.saas_multi_tennant_app.entities.Product;
import ali.ragab.saas_multi_tennant_app.entities.StockBalance;
import ali.ragab.saas_multi_tennant_app.entities.Vendor;
import ali.ragab.saas_multi_tennant_app.exceptions.ResourceNotFoundException;
import ali.ragab.saas_multi_tennant_app.repositories.ProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderLineRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderRepository;
import ali.ragab.saas_multi_tennant_app.repositories.StockBalanceRepository;
import ali.ragab.saas_multi_tennant_app.repositories.PurchaseOrderSourceRow;
import ali.ragab.saas_multi_tennant_app.repositories.VendorProductRepository;
import ali.ragab.saas_multi_tennant_app.repositories.VendorCatalogSourceRow;
import ali.ragab.saas_multi_tennant_app.repositories.VendorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class KnowledgeSourceSnapshotService {

    private final ProductRepository productRepository;
    private final StockBalanceRepository stockBalanceRepository;
    private final VendorRepository vendorRepository;
    private final VendorProductRepository vendorProductRepository;
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final PurchaseOrderLineRepository purchaseOrderLineRepository;
    private final RecordChunker recordChunker;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public KnowledgeSourceSnapshot loadVendorCatalog(final String vendorId) {
        return loadVendorCatalogLocked(vendorId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public KnowledgeSourceSnapshot loadPurchaseOrder(final String purchaseOrderId) {
        return loadPurchaseOrderLocked(purchaseOrderId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public KnowledgeSourceSnapshot loadStockReport(final String productId, final StockReportPeriod period) {
        return loadStockReportLocked(productId, period);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void requireCurrent(final KnowledgeSourceSnapshot expected) {
        final KnowledgeSourceSnapshot actual;
        try {
            actual = switch (expected.sourceType()) {
                case VENDOR_CATALOG -> loadVendorCatalogLocked(expected.sourceRefId());
                case PURCHASE_ORDER_PRICE -> loadPurchaseOrderLocked(expected.sourceRefId());
                case STOCK_REPORT -> loadStockReportFromReference(expected.sourceRefId());
                default -> throw new IllegalArgumentException("Unsupported source freshness type");
            };
        } catch (final ResourceNotFoundException ex) {
            throw new SourceSnapshotSupersededException();
        }
        if (!expected.fingerprint().equals(actual.fingerprint())) {
            throw new SourceSnapshotSupersededException();
        }
    }

    private KnowledgeSourceSnapshot loadVendorCatalogLocked(final String vendorId) {
        final List<VendorCatalogSourceRow> initialRows = vendorProductRepository.findCatalogSourceRows(vendorId);
        final List<String> candidateProductIds = initialRows.stream().map(VendorCatalogSourceRow::getProductId)
                .distinct().sorted().toList();
        lockProducts(candidateProductIds);
        final Vendor vendor = vendorRepository.findByIdAndDeletedFalseForUpdate(vendorId)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor source was not found"));
        final List<String> entryIds = vendorProductRepository.findCatalogEntryIds(vendorId).stream().sorted().toList();
        for (final String entryId : entryIds) {
            if (vendorProductRepository.lockCatalogEntry(entryId).isEmpty()) {
                throw new SourceSnapshotSupersededException();
            }
        }
        if (!entryIds.equals(vendorProductRepository.findCatalogEntryIds(vendorId).stream().sorted().toList())) {
            throw new SourceSnapshotSupersededException();
        }
        final List<VendorCatalogSourceRow> entries = vendorProductRepository.findCatalogSourceRows(vendorId).stream()
                .sorted(java.util.Comparator.comparing(VendorCatalogSourceRow::getEntryId)).toList();
        final List<String> currentProductIds = entries.stream().map(VendorCatalogSourceRow::getProductId)
                .distinct().sorted().toList();
        if (!candidateProductIds.equals(currentProductIds)) {
            throw new SourceSnapshotSupersededException();
        }

        final List<ChunkResult> chunks = new ArrayList<>(entries.size());
        int index = 0;
        for (final VendorCatalogSourceRow entry : entries) {
            chunks.add(recordChunker.vendorCatalog(new RecordChunker.VendorCatalogRecord(
                    vendor.getId(), vendor.getName(), entry.getProductName(), entry.getSku(), entry.getUnitPrice(),
                    entry.getCurrency(), entry.getMinimumOrderQuantity(), entry.getLeadTimeDays(), entry.getValidFrom(),
                    entry.getValidTo(), entry.getEntryActive(), entry.getProductActive(), entry.getProductDeleted()), index++));
        }
        return snapshot(KnowledgeSourceType.VENDOR_CATALOG, vendor.getId(),
                vendor.getName() + " catalog", vendor.getId(), null, chunks);
    }

    private KnowledgeSourceSnapshot loadPurchaseOrderLocked(final String purchaseOrderId) {
        final List<PurchaseOrderSourceRow> initialRows = purchaseOrderRepository.findFinalizedSourceRows(purchaseOrderId);
        if (initialRows.isEmpty()) {
            throw new SourceSnapshotSupersededException();
        }
        final String vendorId = initialRows.getFirst().getVendorId();
        final List<String> candidateProductIds = initialRows.stream().map(PurchaseOrderSourceRow::getProductId)
                .distinct().sorted().toList();
        lockProducts(candidateProductIds);
        if (vendorRepository.lockSourceVendor(vendorId).isEmpty()) {
            throw new SourceSnapshotSupersededException();
        }
        if (purchaseOrderRepository.lockSourceOrder(purchaseOrderId).isEmpty()) {
            throw new SourceSnapshotSupersededException();
        }
        final List<String> lineIds = purchaseOrderLineRepository.findSourceLineIds(purchaseOrderId).stream()
                .sorted().toList();
        for (final String lineId : lineIds) {
            if (purchaseOrderLineRepository.lockSourceLine(lineId).isEmpty()) {
                throw new SourceSnapshotSupersededException();
            }
        }
        if (!lineIds.equals(purchaseOrderLineRepository.findSourceLineIds(purchaseOrderId).stream().sorted().toList())) {
            throw new SourceSnapshotSupersededException();
        }
        final List<PurchaseOrderSourceRow> lines = purchaseOrderRepository.findFinalizedSourceRows(purchaseOrderId).stream()
                .sorted(java.util.Comparator.comparing(PurchaseOrderSourceRow::getLineId)).toList();
        final List<String> currentProductIds = lines.stream().map(PurchaseOrderSourceRow::getProductId)
                .distinct().sorted().toList();
        if (lines.isEmpty() || !candidateProductIds.equals(currentProductIds)
                || !lines.getFirst().getVendorId().equals(vendorId)) {
            throw new SourceSnapshotSupersededException();
        }
        final PurchaseOrderSourceRow first = lines.getFirst();
        final LocalDate finalizedDate = first.getFinalizedAt() == null ? null : first.getFinalizedAt().toLocalDate();
        final List<ChunkResult> chunks = new ArrayList<>(lines.size());
        int index = 0;
        for (final PurchaseOrderSourceRow line : lines) {
            chunks.add(recordChunker.purchaseOrderPrice(new RecordChunker.PurchaseOrderPriceRecord(
                    line.getVendorId(), line.getOrderReference(), line.getVendorName(), line.getProductName(),
                    line.getSku(), line.getQuantity(), line.getUnitPrice(), line.getCurrency(), finalizedDate), index++));
        }
        return snapshot(KnowledgeSourceType.PURCHASE_ORDER_PRICE, first.getOrderId(),
                "Purchase order " + first.getOrderReference(), first.getVendorId(), finalizedDate, chunks);
    }

    private void lockProducts(final List<String> productIds) {
        if (productIds.isEmpty()) {
            return;
        }
        for (final String productId : productIds) {
            if (productRepository.lockSourceProduct(productId).isEmpty()) {
                throw new SourceSnapshotSupersededException();
            }
        }
    }

    private KnowledgeSourceSnapshot loadStockReportFromReference(final String sourceRefId) {
        final int separator = sourceRefId == null ? -1 : sourceRefId.lastIndexOf(':');
        if (separator <= 0 || separator == sourceRefId.length() - 1) {
            throw new SourceSnapshotSupersededException();
        }
        try {
            final String productId = sourceRefId.substring(0, separator);
            final StockReportPeriod period = StockReportPeriod.fromKey(sourceRefId.substring(separator + 1));
            return loadStockReportLocked(productId, period);
        } catch (final ResourceNotFoundException missing) {
            throw missing;
        } catch (final RuntimeException invalidReference) {
            throw new SourceSnapshotSupersededException();
        }
    }

    /** Caller owns the transaction; lock order is Product then StockBalance. */
    private KnowledgeSourceSnapshot loadStockReportLocked(
            final String productId, final StockReportPeriod period) {
        if (productId == null || productId.isBlank() || period == null) {
            throw new SourceSnapshotSupersededException();
        }
        final Product product = productRepository.findByIdAndDeletedFalseForUpdate(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Stock report product was not found"));
        final StockBalance balance = stockBalanceRepository.findByProductIdForUpdate(productId).orElse(null);
        final int onHand = balance == null || balance.getOnHand() == null ? 0 : balance.getOnHand();
        final int reserved = balance == null || balance.getReserved() == null ? 0 : balance.getReserved();
        final ChunkResult chunk = recordChunker.stockReport(new RecordChunker.StockReportRecord(
                product.getName(), product.getReference(), product.getUnitOfMeasure(), onHand, reserved,
                product.getAlertThreshold(), product.getActive(), period.weekStart(), period.key()), 0);
        return snapshot(KnowledgeSourceType.STOCK_REPORT, period.sourceReference(productId),
                "Stock report " + product.getReference() + " " + period.key(), null, period.weekStart(),
                List.of(chunk));
    }

    private KnowledgeSourceSnapshot snapshot(
            final KnowledgeSourceType type,
            final String sourceRef,
            final String title,
            final String vendorId,
            final LocalDate date,
            final List<ChunkResult> chunks) {
        final StringBuilder contentBuilder = new StringBuilder();
        for (final ChunkResult chunk : chunks) {
            if (!contentBuilder.isEmpty()) {
                contentBuilder.append("\n\n");
            }
            contentBuilder.append(chunk.content());
        }
        final String content = contentBuilder.toString();
        final StringBuilder canonical = new StringBuilder(type.name()).append('\n').append(sourceRef).append('\n');
        for (final ChunkResult chunk : chunks) {
            append(canonical, Integer.toString(chunk.chunkIndex()));
            append(canonical, chunk.content());
            append(canonical, chunk.sourceType().name());
            append(canonical, chunk.vendorId());
            append(canonical, chunk.sku());
            append(canonical, chunk.documentDate() == null ? null : chunk.documentDate().toString());
        }
        return new KnowledgeSourceSnapshot(type, sourceRef, title, vendorId, date, content,
                KnowledgeContentHash.sha256(canonical.toString()), chunks);
    }

    private void append(final StringBuilder target, final String value) {
        if (value == null) {
            target.append("-1:");
        } else {
            target.append(value.getBytes(StandardCharsets.UTF_8).length).append(':').append(value);
        }
        target.append('\n');
    }
}
