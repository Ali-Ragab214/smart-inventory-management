package ali.ragab.saas_multi_tennant_app.entities;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalStatus;
import ali.ragab.saas_multi_tennant_app.common.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@SuperBuilder
@Entity
@Table(name = "approval_requests")
@SQLDelete(sql = "UPDATE approval_requests SET deleted = true WHERE id = ? AND version = ?")
@SQLRestriction("deleted = false")
public class ApprovalRequest extends AbstractEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "agent_type", nullable = false, length = 50)
    private AgentType agentType;

    @Column(name = "run_id", length = 36)
    private String runId;

    @Column(name = "step_number")
    private Integer stepNumber;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", columnDefinition = "jsonb", nullable = false)
    private JsonNode payload;

//we save the decision in the payload, but we also save the reviewed payload in case the manager wants to edit it before approving it. This way we can keep track of what was approved and what was not.
    //يعني بايلود هنخزن فيه القرار بتاع الايجينت و ريفيود وان لو المدير البشري  هيعدل الاقتراح وهكذا
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "reviewed_payload", columnDefinition = "jsonb")
    private JsonNode reviewedPayload;

    @Column(name = "reasoning", columnDefinition = "TEXT")
    private String reasoning;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private ApprovalStatus status = ApprovalStatus.PENDING;


    @Column(name = "reviewed_by", length = 255)
    private String reviewedBy;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;



    @Column(name = "review_note", columnDefinition = "TEXT")
    private String reviewNote;

    @Column(name = "target_type", length = 60)
    private String targetType;

    @Column(name = "target_id", length = 36)
    private String targetId;

    @Builder.Default
    @Column(name = "processed", nullable = false)
    private Boolean processed = false;

    @Column(name = "processing_error", columnDefinition = "TEXT")
    private String processingError;

    //i have used optimistic locking here to prevent concurrent updates to the same approval request. This is important because we want to make sure that if two managers are reviewing the same request at the same time, only one of them can approve or reject it. The other manager will get an error and will have to refresh the page to see the updated status.
    //if we have 2 managers and one of them update the reviewed payload and at the same time the other manager update the reviewed payload, we want to make sure that only one of them can update the approval request. The other manager will get an error and will have to refresh the page to see the updated status.
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public JsonNode effectivePayload() {
        return reviewedPayload != null ? reviewedPayload : payload;
    }
}
