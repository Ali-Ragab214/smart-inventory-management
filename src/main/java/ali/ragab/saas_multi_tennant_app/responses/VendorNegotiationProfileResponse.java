package ali.ragab.saas_multi_tennant_app.responses;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class VendorNegotiationProfileResponse {

    private String vendorId;
    private Integer maxRoundsDefault;
    private Boolean active;
    private LocalDateTime updatedAt;

    // NOTE: floorPriceRatio and concessionRate are intentionally omitted.
    // These simulation parameters must NOT be exposed through the API
    // to prevent the negotiation agent from "knowing" the vendor's floor.
}
