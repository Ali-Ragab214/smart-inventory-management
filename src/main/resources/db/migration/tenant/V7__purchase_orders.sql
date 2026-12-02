-- V7: Purchase orders & lines (P2-T2)

CREATE SEQUENCE purchase_order_number_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

CREATE TABLE purchase_orders (
    id                      VARCHAR(36)    NOT NULL PRIMARY KEY,
    reference               VARCHAR(50)    NOT NULL,
    vendor_id               VARCHAR(36)    NOT NULL,
    status                  VARCHAR(30)    NOT NULL,
    source                  VARCHAR(30)    NOT NULL DEFAULT 'MANUAL',
    currency                VARCHAR(3)     NOT NULL DEFAULT 'USD',
    subtotal                NUMERIC(19, 2) NOT NULL,
    total                   NUMERIC(19, 2) NOT NULL,
    expected_delivery_date  DATE,
    notes                   TEXT,
    reasoning               TEXT,
    approval_id             VARCHAR(36),
    negotiation_id          VARCHAR(36),
    rejection_reason        TEXT,
    cancellation_reason     TEXT,
    approved_by             VARCHAR(255),
    approved_at             TIMESTAMP,
    finalized_at            TIMESTAMP,
    version                 BIGINT         NOT NULL DEFAULT 0,
    created_at              TIMESTAMP      NOT NULL DEFAULT now(),
    updated_at              TIMESTAMP,
    created_by              VARCHAR(255)   NOT NULL,
    updated_by              VARCHAR(255),
    deleted                 BOOLEAN        NOT NULL DEFAULT FALSE,

    CONSTRAINT fk_purchase_orders_vendor
        FOREIGN KEY (vendor_id) REFERENCES vendors (id),
    CONSTRAINT chk_purchase_orders_subtotal
        CHECK (subtotal >= 0),
    CONSTRAINT chk_purchase_orders_total
        CHECK (total >= 0)
);

CREATE UNIQUE INDEX uq_purchase_orders_reference
    ON purchase_orders (reference) WHERE deleted = false;

CREATE INDEX idx_purchase_orders_status_created_at
    ON purchase_orders (status, created_at);

CREATE INDEX idx_purchase_orders_vendor_status
    ON purchase_orders (vendor_id, status);

CREATE TABLE purchase_order_lines (
    id                  VARCHAR(36)    NOT NULL PRIMARY KEY,
    purchase_order_id   VARCHAR(36)    NOT NULL,
    product_id          VARCHAR(36)    NOT NULL,
    quantity            INTEGER        NOT NULL,
    unit_price          NUMERIC(19, 4) NOT NULL,
    line_total          NUMERIC(19, 2) NOT NULL,
    received_quantity   INTEGER        NOT NULL DEFAULT 0,
    created_at          TIMESTAMP      NOT NULL DEFAULT now(),
    updated_at          TIMESTAMP,
    created_by          VARCHAR(255)   NOT NULL,
    updated_by          VARCHAR(255),
    deleted             BOOLEAN        NOT NULL DEFAULT FALSE,

    CONSTRAINT fk_po_lines_purchase_order
        FOREIGN KEY (purchase_order_id) REFERENCES purchase_orders (id),
    CONSTRAINT fk_po_lines_product
        FOREIGN KEY (product_id) REFERENCES products (id),
    CONSTRAINT chk_po_lines_quantity
        CHECK (quantity > 0),
    CONSTRAINT chk_po_lines_unit_price
        CHECK (unit_price >= 0),
    CONSTRAINT chk_po_lines_line_total
        CHECK (line_total >= 0),
    CONSTRAINT chk_po_lines_received_quantity
        CHECK (received_quantity >= 0)
);

CREATE UNIQUE INDEX uq_po_lines_po_product
    ON purchase_order_lines (purchase_order_id, product_id) WHERE deleted = false;

CREATE INDEX idx_po_lines_product_id
    ON purchase_order_lines (product_id);
