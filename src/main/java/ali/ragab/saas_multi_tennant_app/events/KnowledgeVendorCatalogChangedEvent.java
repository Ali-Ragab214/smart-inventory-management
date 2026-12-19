package ali.ragab.saas_multi_tennant_app.events;

public record KnowledgeVendorCatalogChangedEvent(String tenantId, String vendorId) {
}
