package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.agents.common.AgentType;
import ali.ragab.saas_multi_tennant_app.entities.AgentRunLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

@org.springframework.stereotype.Repository
public interface AgentRunLogRepository extends Repository<AgentRunLog, String> {

    AgentRunLog save(AgentRunLog log);

    Optional<AgentRunLog> findById(String id);

    List<AgentRunLog> findByRunIdOrderByStepNumberAsc(String runId);

    Page<AgentRunLog> findByAgentTypeOrderByCreatedAtDesc(AgentType agentType, Pageable pageable);

    @Query("SELECT COALESCE(MAX(l.stepNumber), 0) FROM AgentRunLog l WHERE l.runId = :runId")
    int findMaxStepNumberByRunId(@Param("runId") String runId);
}
