package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.entities.AgentRun;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface AgentRunRepository extends JpaRepository<AgentRun, String>, JpaSpecificationExecutor<AgentRun> {

    Optional<AgentRun> findByIdAndDeletedFalse(String id);
}
