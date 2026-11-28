-- V4: Indexes for low-stock dashboard queries (P1-T3, conflict #16)

-- Composite index for filtering active products by alert_threshold
CREATE INDEX IF NOT EXISTS idx_products_deleted_threshold
    ON products (deleted, alert_threshold);

-- Index for stock_balances.on_hand to accelerate low-stock joins
CREATE INDEX IF NOT EXISTS idx_stock_balances_on_hand
    ON stock_balances (on_hand);
