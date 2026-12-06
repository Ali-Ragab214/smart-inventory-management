-- V8: Agent execution tracking, append-only audit logs, and HITL approval queue (P3-T1)
-- Note: V4-V7 are already occupied by P1-T3 (V4), P2-T1 (V5, V6), and P2-T2 (V7).

CREATE TABLE agent_runs (
    id          VARCHAR(36)  NOT NULL PRIMARY KEY,
    agent_type  VARCHAR(50)  NOT NULL,
    status      VARCHAR(30)  NOT NULL,
    trigger     VARCHAR(100) NOT NULL,
    started_at  TIMESTAMP    NOT NULL DEFAULT now(),
    finished_at TIMESTAMP,
    summary     TEXT,
    error       TEXT,
    created_at  TIMESTAMP    NOT NULL DEFAULT now(),
    updated_at  TIMESTAMP,
    created_by  VARCHAR(255) NOT NULL,
    updated_by  VARCHAR(255),
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE,

    CONSTRAINT chk_agent_runs_status
        CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'WAITING_APPROVAL', 'ESCALATED'))
);

CREATE INDEX idx_agent_runs_type_started
    ON agent_runs (agent_type, started_at DESC);

CREATE INDEX idx_agent_runs_status
    ON agent_runs (status);

-- Append-only audit log of every agent step.
CREATE TABLE agent_run_logs (
    id                 VARCHAR(36)  NOT NULL PRIMARY KEY,
    agent_type         VARCHAR(50)  NOT NULL,
    run_id             VARCHAR(36)  NOT NULL,
    step_number        INTEGER      NOT NULL,
    step_name          VARCHAR(150) NOT NULL,
    input              JSONB,
    output             JSONB,
    status             VARCHAR(30)  NOT NULL,
    error              TEXT,
    linked_approval_id VARCHAR(36),
    created_at         TIMESTAMP    NOT NULL DEFAULT now(),
    created_by         VARCHAR(255) NOT NULL,

    CONSTRAINT fk_agent_run_logs_run
        FOREIGN KEY (run_id) REFERENCES agent_runs (id),
    CONSTRAINT chk_agent_run_logs_step_number
        CHECK (step_number >= 1)
);

CREATE INDEX idx_agent_run_logs_run_step
    ON agent_run_logs (run_id, step_number);

CREATE INDEX idx_agent_run_logs_type_created
    ON agent_run_logs (agent_type, created_at DESC);

CREATE INDEX idx_agent_run_logs_linked_approval
    ON agent_run_logs (linked_approval_id);

-- Human-in-the-loop approval queue.
-- Note: reviewed_by stores the user id from public.users without a cross-schema FK
-- so that tenant schemas remain self-contained and independently migratable/droppable.
CREATE TABLE approval_requests (
    id               VARCHAR(36)  NOT NULL PRIMARY KEY,
    agent_type       VARCHAR(50)  NOT NULL,
    run_id           VARCHAR(36),
    step_number      INTEGER,
    payload          JSONB        NOT NULL,
    reasoning        TEXT,
    status           VARCHAR(30)  NOT NULL DEFAULT 'PENDING',
    reviewed_by      VARCHAR(255),
    reviewed_at      TIMESTAMP,
    reviewed_payload JSONB,
    review_note      TEXT,
    target_type      VARCHAR(60),
    target_id        VARCHAR(36),
    processed        BOOLEAN      NOT NULL DEFAULT FALSE,
    processing_error TEXT,
    version          BIGINT       NOT NULL DEFAULT 0,
    created_at       TIMESTAMP    NOT NULL DEFAULT now(),
    updated_at       TIMESTAMP,
    created_by       VARCHAR(255) NOT NULL,
    updated_by       VARCHAR(255),
    deleted          BOOLEAN      NOT NULL DEFAULT FALSE,

    CONSTRAINT fk_approval_requests_run
        FOREIGN KEY (run_id) REFERENCES agent_runs (id),
    CONSTRAINT chk_approval_requests_status
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED'))
);

CREATE INDEX idx_approval_requests_status_type_created
    ON approval_requests (status, agent_type, created_at);

CREATE INDEX idx_approval_requests_run_id
    ON approval_requests (run_id);

CREATE INDEX idx_approval_requests_target
    ON approval_requests (target_type, target_id);

CREATE UNIQUE INDEX uq_approval_requests_pending_run_step
    ON approval_requests (run_id, step_number)
    WHERE status = 'PENDING' AND run_id IS NOT NULL AND step_number IS NOT NULL;
