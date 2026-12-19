-- Durable lifecycle coordination for RAG ingestion attempts. Existing documents
-- receive version zero; an attempt id is assigned only while an ingestion runs.

ALTER TABLE knowledge_documents
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE knowledge_documents
    ADD COLUMN ingestion_attempt_id VARCHAR(36);
