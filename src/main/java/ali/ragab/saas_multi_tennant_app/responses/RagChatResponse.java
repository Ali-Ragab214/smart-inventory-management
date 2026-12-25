package ali.ragab.saas_multi_tennant_app.responses;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class RagChatResponse {

    private String queryId;
    private String answer;
    private boolean grounded;
    private List<SourceItem> sources;
    private ExactLastPrice exactLastPrice;

    @Data
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class SourceItem {
        private String documentId;
        private String title;
        private KnowledgeSourceType sourceType;
        private String vendorId;
        private String sku;
        private LocalDate docDate;
        private int chunkIndex;
        private String snippet;
        private Double score;
    }

    @Data
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class ExactLastPrice {
        private BigDecimal unitPrice;
        private String currency;
        private String poReference;
        private LocalDate poDate;
        private String vendorId;
        private String sku;
    }
}
