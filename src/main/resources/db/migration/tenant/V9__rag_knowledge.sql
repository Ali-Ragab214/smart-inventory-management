-- V9: Tenant-scoped RAG knowledge storage (P4-T1).
-- The vector extension is installed once in public by common/V2. Tenant Flyway
-- migrations use the tenant schema as their default schema, so the type is
-- explicitly qualified below rather than relying on search_path.

CREATE TABLE knowledge_documents (
    id              VARCHAR(36)  NOT NULL PRIMARY KEY,
    source_type     VARCHAR(50)  NOT NULL,
    source_ref_id   VARCHAR(255) NOT NULL,
    vendor_id       VARCHAR(36),
    sku             VARCHAR(255),
    title           VARCHAR(500) NOT NULL,
    content         TEXT,
    content_hash    VARCHAR(64),
    doc_date        DATE,
    status          VARCHAR(30)  NOT NULL,
    metadata        JSONB        NOT NULL DEFAULT '{}'::jsonb,
    error           TEXT,
    created_at      TIMESTAMP    NOT NULL DEFAULT now(),
    updated_at      TIMESTAMP,
    created_by      VARCHAR(255) NOT NULL,
    updated_by      VARCHAR(255),
    deleted         BOOLEAN      NOT NULL DEFAULT FALSE,

    CONSTRAINT chk_knowledge_documents_source_type
        CHECK (source_type IN (
            'CONTRACT',
            'VENDOR_CATALOG',
            'PURCHASE_ORDER_PRICE',
            'STOCK_REPORT',
            'NEGOTIATION_TRANSCRIPT'
        )),
    CONSTRAINT chk_knowledge_documents_status
        CHECK (status IN ('PROCESSING', 'READY', 'FAILED')),
    CONSTRAINT chk_knowledge_documents_title_not_blank
        CHECK (length(btrim(title)) > 0),
    CONSTRAINT chk_knowledge_documents_ready_has_content
        CHECK (status <> 'READY' OR (content IS NOT NULL AND content_hash IS NOT NULL))
);

-- A soft-deleted source may be uploaded or generated again without modifying
-- the historical document row.
CREATE UNIQUE INDEX uq_knowledge_documents_active_source
    ON knowledge_documents (source_type, source_ref_id)
    WHERE deleted = false;

CREATE INDEX idx_knowledge_documents_vendor_sku
    ON knowledge_documents (vendor_id, sku)
    WHERE deleted = false;

CREATE INDEX idx_knowledge_documents_source_doc_date
    ON knowledge_documents (source_type, doc_date DESC)
    WHERE deleted = false;

CREATE INDEX idx_knowledge_documents_status_created_at
    ON knowledge_documents (status, created_at DESC)
    WHERE deleted = false;

CREATE TABLE knowledge_chunks (
    id              VARCHAR(36)       NOT NULL PRIMARY KEY,
    document_id     VARCHAR(36)       NOT NULL,
    chunk_index     INTEGER           NOT NULL,
    content         TEXT              NOT NULL,
    token_count     INTEGER           NOT NULL,
    source_type     VARCHAR(50)       NOT NULL,
    vendor_id       VARCHAR(36),
    sku             VARCHAR(255),
    doc_date        DATE,
    embedding       public.vector(768) NOT NULL,
    created_at      TIMESTAMP         NOT NULL DEFAULT now(),
    created_by      VARCHAR(255)      NOT NULL,

    CONSTRAINT fk_knowledge_chunks_document
        FOREIGN KEY (document_id) REFERENCES knowledge_documents (id) ON DELETE CASCADE,
    CONSTRAINT uq_knowledge_chunks_document_index
        UNIQUE (document_id, chunk_index),
    CONSTRAINT chk_knowledge_chunks_index
        CHECK (chunk_index >= 0),
    CONSTRAINT chk_knowledge_chunks_token_count
        CHECK (token_count >= 0),
    CONSTRAINT chk_knowledge_chunks_content_not_blank
        CHECK (length(btrim(content)) > 0),
    CONSTRAINT chk_knowledge_chunks_source_type
        CHECK (source_type IN (
            'CONTRACT',
            'VENDOR_CATALOG',
            'PURCHASE_ORDER_PRICE',
            'STOCK_REPORT',
            'NEGOTIATION_TRANSCRIPT'
        ))
);

CREATE INDEX idx_knowledge_chunks_document_id
    ON knowledge_chunks (document_id);

CREATE INDEX idx_knowledge_chunks_vendor_sku
    ON knowledge_chunks (vendor_id, sku);

CREATE INDEX idx_knowledge_chunks_source_doc_date
    ON knowledge_chunks (source_type, doc_date DESC);

-- Exact cosine search is used initially. An HNSW index is intentionally deferred
-- until it is benchmarked against the deployment's pgvector version and workload.

CREATE TABLE rag_queries (
    id                  VARCHAR(36)  NOT NULL PRIMARY KEY,
    question            TEXT         NOT NULL,
    answer              TEXT,
    retrieved_chunk_ids JSONB        NOT NULL DEFAULT '[]'::jsonb,
    filters             JSONB        NOT NULL DEFAULT '{}'::jsonb,
    latency_ms          INTEGER      NOT NULL,
    model               VARCHAR(255) NOT NULL,
    created_at          TIMESTAMP    NOT NULL DEFAULT now(),
    created_by          VARCHAR(255) NOT NULL,

    CONSTRAINT chk_rag_queries_question_not_blank
        CHECK (length(btrim(question)) > 0),
    CONSTRAINT chk_rag_queries_latency_ms
        CHECK (latency_ms >= 0)
);

CREATE INDEX idx_rag_queries_created_at
    ON rag_queries (created_at DESC);
