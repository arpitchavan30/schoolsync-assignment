## SchoolSync Schema Registry & Clean-Table Service

**What**: Spring Boot 4 / Java 21 service implementing all endpoints in `openapi.yaml` (plus bonus activate/rollback).

**How it works**: see README and `docs/adr-001.md`. Rules live in a pure `domain` package; SQL builds clean tables
set-based inside PostgreSQL; identifiers are never client text; the tenant is bound once and read from `TenantContext`.

**Verified**: `make test` (~84 tests, real PostgreSQL + real seed data). Green Valley attendance: 250,000 received,
249,875 loaded, 125 rejected, built in ~6 s. Term 2 scenarios (type_widened, column_removed) covered.

**Review focus**: `db/CleanTables` (build SQL), `db/Sql`, `tenant/*`, `service/SuggestionService` (approval rules).

**Not done / notes**: in-process queue and file-based API keys (see ADR). Starter `openapi.yaml`, `seed/*`, `tests/public/*` untouched.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
