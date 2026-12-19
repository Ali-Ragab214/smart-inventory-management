package ali.ragab.saas_multi_tennant_app.events;

public record KnowledgeProductChangedEvent(String tenantId, String productId) {
}
