package ali.ragab.saas_multi_tennant_app.agents.rag;

import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.RecordChunker;
import ali.ragab.saas_multi_tennant_app.agents.rag.ingest.TokenEstimator;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StockReportPeriodTest {

    @Test
    void sourceReferenceUsesIsoWeekYearAndUtcMondayAcrossYearBoundary() {
        final StockReportPeriod beforeMonday = StockReportPeriod.at(Instant.parse("2026-01-04T23:59:59Z"));
        final StockReportPeriod monday = StockReportPeriod.at(Instant.parse("2026-01-05T00:00:00Z"));

        assertEquals(LocalDate.of(2025, 12, 29), beforeMonday.weekStart());
        assertEquals("2026-W01", beforeMonday.key());
        assertEquals("product-uuid:2026-W01", beforeMonday.sourceReference("product-uuid"));
        assertEquals(LocalDate.of(2026, 1, 5), monday.weekStart());
        assertEquals("2026-W02", monday.key());
        assertEquals(beforeMonday, StockReportPeriod.fromKey("2026-W01"));
    }

    @Test
    void stockChunkIncludesApprovedFieldsAndStableWeekDate() {
        final RecordChunker chunker = new RecordChunker(new TokenEstimator());
        final StockReportPeriod period = StockReportPeriod.fromKey("2026-W01");
        final var chunk = chunker.stockReport(new RecordChunker.StockReportRecord(
                "Widget", "SKU-1", "BOX", 12, 3, 5, false, period.weekStart(), period.key()), 0);

        assertEquals(0, chunk.chunkIndex());
        assertEquals(KnowledgeSourceType.STOCK_REPORT, chunk.sourceType());
        assertEquals("SKU-1", chunk.sku());
        assertEquals(period.weekStart(), chunk.documentDate());
        assertTrue(chunk.content().contains("Unit: BOX"));
        assertTrue(chunk.content().contains("On hand: 12"));
        assertTrue(chunk.content().contains("Reserved: 3"));
        assertTrue(chunk.content().contains("Reorder level: 5"));
        assertTrue(chunk.content().contains("Active: false"));
        assertTrue(chunk.content().contains("Week starting: 2025-12-29"));
        assertTrue(chunk.content().contains("Reporting period: 2026-W01"));
    }
}
