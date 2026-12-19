package ali.ragab.saas_multi_tennant_app.events;

/** Identifies a tenant-owned product whose current-week stock report needs refresh. */
public record KnowledgeStockReportChangedEvent(String tenantId, String productId) {
}
