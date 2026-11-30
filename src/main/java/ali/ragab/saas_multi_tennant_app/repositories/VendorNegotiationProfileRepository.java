package ali.ragab.saas_multi_tennant_app.repositories;

import ali.ragab.saas_multi_tennant_app.entities.VendorNegotiationProfile;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VendorNegotiationProfileRepository extends JpaRepository<VendorNegotiationProfile, String> {
}
