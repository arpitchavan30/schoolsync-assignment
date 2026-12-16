-- 1. "Same design twice is the same version" means identical to the LATEST version. A design may legitimately
--    return to an older one, so the hash is indexed, not unique.
ALTER TABLE dataset_versions DROP CONSTRAINT dataset_versions_tenant_id_dataset_design_hash_key;
CREATE INDEX dataset_versions_hash_idx ON dataset_versions (tenant_id, dataset, design_hash);

-- 2. Saved versions are never edited or deleted. The database enforces it, not just the code.
CREATE FUNCTION ss_forbid_version_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'dataset_versions is append-only (version rows are immutable)';
END;
$$;
CREATE TRIGGER dataset_versions_immutable BEFORE UPDATE OR DELETE ON dataset_versions
    FOR EACH ROW EXECUTE FUNCTION ss_forbid_version_change();
CREATE TRIGGER dataset_versions_no_truncate BEFORE TRUNCATE ON dataset_versions
    FOR EACH STATEMENT EXECUTE FUNCTION ss_forbid_version_change();

-- 3. Clean tables are named from a sequence (clean_<n>), never from client data.
CREATE SEQUENCE clean_table_seq;

-- Replaced clean tables are dropped a little later, so a reader that already looked up the old name
-- does not hit a missing table.
CREATE TABLE retired_tables (
    table_name  TEXT PRIMARY KEY,
    retired_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 4. Rejected values are ordered by source_file (byte order), source_row, column. 'ord' is that order,
--    so paging is a simple "ord > cursor".
ALTER TABLE rejected_values ALTER COLUMN source_file TYPE TEXT COLLATE "C";
ALTER TABLE rejected_values ADD COLUMN ord BIGINT NOT NULL DEFAULT 0;
DROP INDEX rejected_values_idx;
CREATE INDEX rejected_values_page_idx ON rejected_values (tenant_id, dataset, version, ord);

-- 5. Bonus: the version readers see. One row per dataset, switched in a single statement.
CREATE TABLE active_versions (
    tenant_id         TEXT        NOT NULL,
    dataset           TEXT        NOT NULL,
    active_version    INTEGER     NOT NULL,
    previous_version  INTEGER,
    switched_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, dataset),
    FOREIGN KEY (tenant_id, dataset, active_version) REFERENCES dataset_versions
);

-- 6. A date from year/month/day that returns NULL for an impossible date instead of raising an error,
--    so one bad value cannot abort a whole set-based build. Mirrors DateFormat.isRealDate in Java.
CREATE FUNCTION ss_make_date(y integer, m integer, d integer) RETURNS date
LANGUAGE sql IMMUTABLE PARALLEL SAFE AS $$
    SELECT CASE WHEN y BETWEEN 1 AND 9999 AND m BETWEEN 1 AND 12 THEN
        CASE WHEN d BETWEEN 1 AND (
            CASE m WHEN 2 THEN CASE WHEN (y % 4 = 0 AND y % 100 <> 0) OR y % 400 = 0 THEN 29 ELSE 28 END
                   WHEN 4 THEN 30 WHEN 6 THEN 30 WHEN 9 THEN 30 WHEN 11 THEN 30 ELSE 31 END)
        THEN make_date(y, m, d) END
    END
$$;
