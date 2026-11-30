-- V6: Case-insensitive vendor code uniqueness & additional check constraints (P2-T1 remediation)

-- P2-6: Align DB unique index with case-insensitive repository check (findByCodeIgnoreCaseAndDeletedFalse)
DROP INDEX IF EXISTS uq_vendors_code;
CREATE UNIQUE INDEX uq_vendors_code
    ON vendors (LOWER(code)) WHERE deleted = false;

-- P2-2: Non-negative default lead time days
ALTER TABLE vendors
    ADD CONSTRAINT chk_vendors_default_lead_time
        CHECK (default_lead_time_days IS NULL OR default_lead_time_days >= 0);

-- P2-1: Validity date range check
ALTER TABLE vendor_products
    ADD CONSTRAINT chk_vendor_products_valid_dates
        CHECK (valid_from IS NULL OR valid_to IS NULL OR valid_to >= valid_from);
