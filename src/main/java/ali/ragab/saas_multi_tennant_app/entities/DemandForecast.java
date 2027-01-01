package ali.ragab.saas_multi_tennant_app.entities;

import ali.ragab.saas_multi_tennant_app.agents.forecast.ExplanationSource;
import ali.ragab.saas_multi_tennant_app.agents.forecast.ForecastConfidence;
import ali.ragab.saas_multi_tennant_app.agents.forecast.ForecastMethod;
import ali.ragab.saas_multi_tennant_app.common.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@SuperBuilder
@Entity
@Table(name = "demand_forecasts")
@SQLDelete(sql = "UPDATE demand_forecasts SET deleted = true WHERE id = ?")
@SQLRestriction("deleted = false")
public class DemandForecast extends AbstractEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false,
            foreignKey = @ForeignKey(name = "fk_demand_forecasts_product"))
    private Product product;

    @Builder.Default
    @Column(name = "generated_at", nullable = false)
    private LocalDateTime generatedAt = LocalDateTime.now();

    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, length = 30)
    private ForecastMethod method;

    @Column(name = "window_days", nullable = false)
    private Integer windowDays;

    @Column(name = "horizon_days", nullable = false)
    private Integer horizonDays;

    @Column(name = "daily_rate", nullable = false, precision = 12, scale = 4)
    private BigDecimal dailyRate;

    //الكميه المتوقعه من الطلب علي البرودكت
    @Column(name = "predicted_demand", nullable = false, precision = 12, scale = 2)
    private BigDecimal predictedDemand;

    @Enumerated(EnumType.STRING)
    @Column(name = "confidence", nullable = false, length = 20)
    private ForecastConfidence confidence;

    //trendPct: الطلب بيزيد ولا بيقل بنسبة كام؟
    @Column(name = "trend_pct", nullable = false, precision = 8, scale = 2)
    private BigDecimal trendPct;

    @Column(name = "explanation", nullable = false, columnDefinition = "TEXT")
    private String explanation;

    @Enumerated(EnumType.STRING)
    @Column(name = "explanation_source", nullable = false, length = 20)
    private ExplanationSource explanationSource;

    //modelVersion: استخدمنا أنهي نسخة من الخوارزمية؟
    @Column(name = "model_version", nullable = false, length = 100)
    private String modelVersion;

    @Column(name = "run_id", length = 36)
    private String runId;
}
