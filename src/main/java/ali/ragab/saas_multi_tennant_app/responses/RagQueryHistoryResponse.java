package ali.ragab.saas_multi_tennant_app.responses;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class RagQueryHistoryResponse {

    private String queryId;
    private String question;
    private String answer;
    private String model;
    private Integer latencyMs;
    private LocalDateTime createdAt;
    private String createdBy;
    private List<RagChatResponse.SourceItem> sources;
}
