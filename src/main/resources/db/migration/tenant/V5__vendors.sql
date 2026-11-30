-- V5: Vendors & pricing tables (P2-T1)

-- vendors: tenant-local supplier master

CREATE TABLE vendors (
    id              VARCHAR(36)  NOT NULL PRIMARY KEY,
    name            VARCHAR(255) NOT NULL,
    code            VARCHAR(50)  NOT NULL,
    email           VARCHAR(255),
    phone           VARCHAR(50),
    default_lead_time_days INTEGER,
    currency        VARCHAR(3)   NOT NULL DEFAULT 'USD',
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    notes           TEXT,
    created_at      TIMESTAMP    NOT NULL DEFAULT now(),
    updated_at      TIMESTAMP,
    created_by      VARCHAR(255) NOT NULL,
    updated_by      VARCHAR(255),
    deleted         BOOLEAN      NOT NULL DEFAULT FALSE
);

-- Unique vendor code per tenant (soft-delete aware)
CREATE UNIQUE INDEX uq_vendors_code
    ON vendors (code) WHERE deleted = false;

-- Operational indexes
CREATE INDEX idx_vendors_active
    ON vendors (active);
CREATE INDEX idx_vendors_deleted_active
    ON vendors (deleted, active);

-- vendor_products: per-vendor product catalog rows

CREATE TABLE vendor_products (
    id              VARCHAR(36)    NOT NULL PRIMARY KEY,
    vendor_id       VARCHAR(36)    NOT NULL,
    product_id      VARCHAR(36)    NOT NULL,
    unit_price      NUMERIC(19, 4) NOT NULL,
    currency        VARCHAR(3)     NOT NULL DEFAULT 'USD',
    lead_time_days  INTEGER,
    min_order_qty   INTEGER        NOT NULL DEFAULT 1,
    active          BOOLEAN        NOT NULL DEFAULT TRUE,
    valid_from      DATE,
    valid_to        DATE,
    created_at      TIMESTAMP      NOT NULL DEFAULT now(),
    updated_at      TIMESTAMP,
    created_by      VARCHAR(255)   NOT NULL,
    updated_by      VARCHAR(255),
    deleted         BOOLEAN        NOT NULL DEFAULT FALSE,

    CONSTRAINT fk_vendor_products_vendor
        FOREIGN KEY (vendor_id) REFERENCES vendors (id),
    CONSTRAINT fk_vendor_products_product
        FOREIGN KEY (product_id) REFERENCES products (id),
    CONSTRAINT chk_vendor_products_unit_price
        CHECK (unit_price > 0),
    CONSTRAINT chk_vendor_products_lead_time
        CHECK (lead_time_days IS NULL OR lead_time_days >= 0),
    CONSTRAINT chk_vendor_products_moq
        CHECK (min_order_qty >= 1)
);

-- Unique (vendor, product) per tenant (soft-delete aware)
CREATE UNIQUE INDEX uq_vendor_product
    ON vendor_products (vendor_id, product_id) WHERE deleted = false;

-- Index for "which vendors sell this product?" queries
CREATE INDEX idx_vendor_products_product_active
    ON vendor_products (product_id, active);

-- vendor_negotiation_profiles: simulation parameters

CREATE TABLE vendor_negotiation_profiles (
    vendor_id           VARCHAR(36)    NOT NULL PRIMARY KEY,
    floor_price_ratio   NUMERIC(5, 4),
    concession_rate     NUMERIC(5, 4),
    max_rounds_default  INTEGER,
    active              BOOLEAN        NOT NULL DEFAULT TRUE,
    updated_at          TIMESTAMP      NOT NULL DEFAULT now(),

    CONSTRAINT fk_vnp_vendor
        FOREIGN KEY (vendor_id) REFERENCES vendors (id),
    CONSTRAINT chk_vnp_floor_ratio
        CHECK (floor_price_ratio IS NULL OR (floor_price_ratio >= 0 AND floor_price_ratio <= 1)),
    CONSTRAINT chk_vnp_concession_rate
        CHECK (concession_rate IS NULL OR (concession_rate >= 0 AND concession_rate <= 1)),
    CONSTRAINT chk_vnp_max_rounds
        CHECK (max_rounds_default IS NULL OR max_rounds_default >= 1)
);
