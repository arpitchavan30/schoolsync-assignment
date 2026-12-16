-- raw_records is owned by the school-data feed (the seed loader creates it too).
-- This is the exact starter definition, guarded with IF NOT EXISTS so both can coexist.
CREATE TABLE IF NOT EXISTS raw_records (
    id           BIGSERIAL PRIMARY KEY,
    tenant_id    TEXT        NOT NULL,
    dataset      TEXT        NOT NULL,
    source_file  TEXT        NOT NULL,
    source_row   INTEGER     NOT NULL,
    row_data     JSONB       NOT NULL,
    received_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS raw_records_tenant_dataset_idx
    ON raw_records (tenant_id, dataset, source_file, source_row);
