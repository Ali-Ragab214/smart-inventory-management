-- V11: Demand forecasting agent storage (P5-T1)

CREATE TABLE demand_forecasts (
    id                 VARCHAR(36)    NOT NULL PRIMARY KEY,
    product_id         VARCHAR(36)    NOT NULL,
    generated_at       TIMESTAMP      NOT NULL DEFAULT now(),
    method             VARCHAR(30)    NOT NULL,
    window_days        INTEGER        NOT NULL,
    horizon_days       INTEGER        NOT NULL,
    daily_rate         NUMERIC(12, 4) NOT NULL,
    predicted_demand   NUMERIC(12, 2) NOT NULL,
    confidence         VARCHAR(20)    NOT NULL,
    trend_pct          NUMERIC(8, 2)  NOT NULL,
    explanation        TEXT           NOT NULL,
    explanation_source VARCHAR(20)    NOT NULL,
    model_version      VARCHAR(100)   NOT NULL,
    run_id             VARCHAR(36),
    created_at         TIMESTAMP      NOT NULL DEFAULT now(),
    updated_at         TIMESTAMP,
    created_by         VARCHAR(255)   NOT NULL,
    updated_by         VARCHAR(255),
    deleted            BOOLEAN        NOT NULL DEFAULT FALSE,

    CONSTRAINT fk_demand_forecasts_product
        FOREIGN KEY (product_id) REFERENCES products (id),
    CONSTRAINT chk_demand_forecasts_method
        CHECK (method IN ('MOVING_AVERAGE', 'SES')),
    CONSTRAINT chk_demand_forecasts_confidence
        CHECK (confidence IN ('LOW', 'MEDIUM', 'HIGH')),
    CONSTRAINT chk_demand_forecasts_explanation_source
        CHECK (explanation_source IN ('TEMPLATE', 'LLM')),
    CONSTRAINT chk_demand_forecasts_window_days
        CHECK (window_days >= 1),
    CONSTRAINT chk_demand_forecasts_horizon_days
        CHECK (horizon_days >= 1),
    CONSTRAINT chk_demand_forecasts_daily_rate
        CHECK (daily_rate >= 0),
    CONSTRAINT chk_demand_forecasts_predicted_demand
        CHECK (predicted_demand >= 0)
);

CREATE INDEX idx_demand_forecasts_product_generated_at
    ON demand_forecasts (product_id, generated_at DESC);

CREATE INDEX idx_demand_forecasts_confidence
    ON demand_forecasts (confidence);

CREATE INDEX idx_demand_forecasts_run_id
    ON demand_forecasts (run_id);
