package ali.ragab.saas_multi_tennant_app.events;

public record KnowledgePurchaseOrderFinalizedEvent(String tenantId, String purchaseOrderId) {
}
