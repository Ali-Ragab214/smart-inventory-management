package ali.ragab.saas_multi_tennant_app.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
@Table(name = "vendor_negotiation_profiles")
public class VendorNegotiationProfile {

    @Id
    @Column(name = "vendor_id", nullable = false)
    private String vendorId;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vendor_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(name = "fk_vnp_vendor"))
    private Vendor vendor;

    @Column(name = "floor_price_ratio", precision = 5, scale = 4)
    private BigDecimal floorPriceRatio;

    @Column(name = "concession_rate", precision = 5, scale = 4)
    private BigDecimal concessionRate;

    @Column(name = "max_rounds_default")
    private Integer maxRoundsDefault;

    @Builder.Default
    @Column(name = "active", nullable = false)
    private Boolean active = true;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    void setUpdatedTimestamp() {
        this.updatedAt = LocalDateTime.now();
    }
}
