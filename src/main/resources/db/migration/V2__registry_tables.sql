-- Suggestions and the check result recorded for them.
CREATE TABLE suggestions (
    id          UUID PRIMARY KEY,
    tenant_id   TEXT        NOT NULL,
    dataset     TEXT        NOT NULL,
    design      JSONB       NOT NULL,          -- the suggested columns, as received
    decision    TEXT        NOT NULL CHECK (decision IN ('approved', 'needs_review', 'rejected')),
    result      JSONB       NOT NULL,          -- latest SuggestionResult (checks, version, change_type)
    version     INTEGER,                       -- saved version, when approved
    approved_by TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX suggestions_tenant_idx ON suggestions (tenant_id, dataset);

-- Immutable, numbered table designs. The same design saved twice is the same version.
CREATE TABLE dataset_versions (
    tenant_id    TEXT        NOT NULL,
    dataset      TEXT        NOT NULL,
    version      INTEGER     NOT NULL CHECK (version >= 1),
    design_hash  TEXT        NOT NULL,
    columns      JSONB       NOT NULL,
    change_type  TEXT        NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, dataset, version),
    UNIQUE (tenant_id, dataset, design_hash)
);

-- Build jobs, polled through GET /jobs/{id}.
CREATE TABLE build_jobs (
    id             UUID PRIMARY KEY,
    tenant_id      TEXT        NOT NULL,
    dataset        TEXT        NOT NULL,
    version        INTEGER     NOT NULL,
    status         TEXT        NOT NULL CHECK (status IN ('queued', 'running', 'succeeded', 'failed')),
    rows_received  BIGINT      NOT NULL DEFAULT 0,
    rows_loaded    BIGINT      NOT NULL DEFAULT 0,
    rows_rejected  BIGINT      NOT NULL DEFAULT 0,
    error          TEXT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    started_at     TIMESTAMPTZ,
    finished_at    TIMESTAMPTZ,
    FOREIGN KEY (tenant_id, dataset, version) REFERENCES dataset_versions
);
CREATE INDEX build_jobs_tenant_idx ON build_jobs (tenant_id, dataset, version);

-- The completed build of a version: which physical clean table readers use.
-- A row appears here only after the table is fully built, so readers never see a half-built table.
CREATE TABLE builds (
    tenant_id     TEXT        NOT NULL,
    dataset       TEXT        NOT NULL,
    version       INTEGER     NOT NULL,
    table_name    TEXT        NOT NULL,
    rows_loaded   BIGINT      NOT NULL,
    rows_rejected BIGINT      NOT NULL,
    completed_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, dataset, version),
    FOREIGN KEY (tenant_id, dataset, version) REFERENCES dataset_versions
);

-- Values that could not be loaded; replaced wholesale when a version is rebuilt.
CREATE TABLE rejected_values (
    tenant_id    TEXT    NOT NULL,
    dataset      TEXT    NOT NULL,
    version      INTEGER NOT NULL,
    source_file  TEXT    NOT NULL,
    source_row   INTEGER NOT NULL,
    column_name  TEXT,                         -- NULL for duplicate_id
    value        TEXT,
    reason       TEXT    NOT NULL CHECK (reason IN ('cannot_convert', 'empty_not_allowed', 'duplicate_id'))
);
CREATE INDEX rejected_values_idx ON rejected_values (tenant_id, dataset, version, source_file, source_row);
