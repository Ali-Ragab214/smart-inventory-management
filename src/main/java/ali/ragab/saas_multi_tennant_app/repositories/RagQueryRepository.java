package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.entities.RagQuery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

import java.util.Optional;

public interface RagQueryRepository extends Repository<RagQuery, String> {

    RagQuery save(RagQuery ragQuery);

    Optional<RagQuery> findById(String id);

    Page<RagQuery> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
