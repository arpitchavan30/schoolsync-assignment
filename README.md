# SchoolSync: Schema Registry & Clean-Table Service

A backend that checks AI column-mapping suggestions against raw school data, saves approved designs as
immutable numbered versions, builds typed clean tables, checks whether two tables join safely, and keeps every
school group's data strictly apart.

Stack: Java 21, Spring Boot 4, PostgreSQL 16, Flyway, plain JDBC (no ORM). See `docs/adr-001.md` for why.

## Run it

Needs: JDK 21, PostgreSQL 16, GNU Make. (Maven is bundled as `./mvnw`.)

```
cp .env.example .env        # DATABASE_URL, TEST_DATABASE_URL (a separate, empty scratch database)
make setup migrate seed     # build, create tables, load term 1 data (371,415 raw rows)
make run                    # serves on http://localhost:8000
make test                   # unit tests + end-to-end tests against TEST_DATABASE_URL
make seed-term2             # later: load term 2 files on top
```

`make test` wipes the schema of `TEST_DATABASE_URL`; it refuses to run if that equals `DATABASE_URL`.
Windows: `make` works from Git Bash; the Makefile calls `mvnw.cmd` there.

API keys and tenants come from `seed/tenants.json`. Send `X-Api-Key`. Endpoints follow `openapi.yaml`
(suggestions, approve, versions, builds + jobs, rows, rejected, joins/check, and the bonus activate/rollback).

## How it works

| Layer | Package | Job |
|---|---|---|
| Request filter | `tenant` | key → tenant; 401 for a missing/unknown key, 404 for another group's path; binds the tenant once |
| Controllers | `api` | validate request shape, call a service, map errors to `application/problem+json` |
| Services | `service` | suggestions/approval, versions, builds, joins, activation |
| Domain (pure Java) | `domain` | casting rules, the checks, version diff, decision, join rules: no DB, fully unit-tested |
| Data access | `db` | SQL; every query takes the tenant from `TenantContext`, never from the URL |

Key behaviours

* **Checks** stream raw rows once through `SuggestionChecker`. `type_cast` passes while at most 0.1% fail
  (so Green Valley attendance, 125 of 250,000, is approved; marks with 160 of 20,000 is not).
* **Decision**: `approved` only if every data check passes and the change needs no person (`first_version`,
  `column_added`, `type_widened`, or identical). Otherwise `needs_review`. A person approving cannot override
  a failing data check (409 with the new result); judgement checks (leading zeros, ambiguous dates) can be approved.
* **Versions** are append-only (a database trigger forbids UPDATE/DELETE/TRUNCATE). Saving takes a per-dataset
  advisory lock, so numbering is gap-free under concurrency. Same design as the latest → same version, no new one.
* **Builds** run on a 2-thread worker; `POST /builds` returns 202 + job id. A clean table is built *beside* the
  live one (`clean_<n>` from a sequence), registered in `builds` in one transaction, and the old table is dropped
  after 60 seconds, so readers never see a half-built table. Rebuilding replaces, never duplicates.
  Green Valley attendance (250,000 rows) builds in about 6 seconds, set-based, inside PostgreSQL.
* **Hostile names**: client text is never SQL. Clean tables are `clean_<number>`; clean columns are the fixed
  `meaning` enum, validated and quoted; the client's `source_name` and dataset only ever travel as bound
  parameters (`row_data ->> :k0`). `db/Sql.java` refuses anything else. Tested with a column named
  `marks"; DROP TABLE raw_records; --`.
* **Tenant isolation**: three layers: filter (key ↔ path), `TenantContext` (queries read the tenant from it),
  and every table keyed by `tenant_id`. Another group's suggestion/job/dataset is a 404 (never 403).
  Paths containing `..`, `;`, `%`, `\` are refused.
* **Bonus**: `activate` builds if needed, refuses (409) if the new version rejects any row the active one loaded
  or changes the sum of a shared numeric column, then switches readers in one row update; `rollback` undoes it.

## Tests

`make test` runs ~84 tests: pure unit tests of the rules, migrations (including "seed loader created the table
first"), and end-to-end tests that start the real service against PostgreSQL and the real seed data (public-test
numbers, term 2 changes, tenant isolation, hostile names, joins, build-twice, activation).
The Python public tests in `tests/public` can be run against a running service as well.

## Known limits

See `docs/adr-001.md` (in-process queue, API keys read from a file, retired-table cleanup).
