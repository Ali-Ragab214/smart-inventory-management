package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.agents.common.ApprovalStatus;
import ali.ragab.saas_multi_tennant_app.entities.ApprovalRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ApprovalRequestRepository
        extends JpaRepository<ApprovalRequest, String>, JpaSpecificationExecutor<ApprovalRequest> {

    Optional<ApprovalRequest> findByIdAndDeletedFalse(String id);

    List<ApprovalRequest> findByRunIdAndDeletedFalseOrderByCreatedAtAsc(String runId);

    boolean existsByRunIdAndStepNumberAndStatusAndDeletedFalse(
            String runId, Integer stepNumber, ApprovalStatus status);
}
