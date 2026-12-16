# SchoolSync. Needs JDK 21 and PostgreSQL 16 only (no Docker, no Python).
#   make setup migrate seed run   starts the service on http://localhost:8000
#   make test                     runs unit tests and the database tests (needs TEST_DATABASE_URL)
# Settings come from the environment, or from a .env file (copy .env.example; never commit it).

-include .env
export

JAR := target/schoolsync.jar
JAVA ?= java
MVN := $(if $(filter Windows_NT,$(OS)),cmd /c .\\mvnw.cmd,./mvnw)

.PHONY: setup migrate seed seed-term2 run test

setup:    ## download dependencies and build the service jar
	$(MVN) -q -DskipTests package

migrate:  ## create every table the service needs, on an empty database
	$(JAVA) -jar $(JAR) migrate

seed:     ## load the term 1 raw rows (make seed-term2 adds the term 2 rows)
	$(JAVA) -jar $(JAR) seed

seed-term2:
	$(JAVA) -jar $(JAR) seed --term=2

run:      ## start the API on http://localhost:8000
	$(JAVA) -jar $(JAR)

test:     ## unit tests + database tests (TEST_DATABASE_URL must point at an empty scratch database)
	$(MVN) -q test
