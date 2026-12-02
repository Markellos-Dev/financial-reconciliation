# Financial Reconciliation Service

[![Build and test](https://github.com/Markellos-Dev/financial-reconciliation/actions/workflows/ci.yml/badge.svg)](https://github.com/Markellos-Dev/financial-reconciliation/actions/workflows/ci.yml)

Import an internal transaction ledger and a payment-provider CSV, reconcile them, and investigate duplicates, missing payments and amount differences. All supplied data is synthetic.

**Java 21 · Spring Boot 3.5 · Oracle JDBC · JDBC · Flyway · SQL · JUnit · Docker**

## What makes this more than CRUD

- Imports validate the entire file before inserting any rows, then commit as one transaction.
- An `Idempotency-Key` plus SHA-256 content hash prevents retries from importing the same file twice; conflicting reuse returns 409.
- Matching uses `(account, reference, currency)`, so identical references in different currencies cannot silently match.
- Amounts use `BigDecimal` and fixed-precision SQL columns. CSV values must be plain decimals with at most two fractional digits.
- Duplicate business references remain in the ledger as evidence and are classified explicitly, rather than silently discarded.
- Reconciliation runs are durable and repeat requests for the same pair return the existing run.

## Quick start

```sh
cp .env.example .env
# Edit both passwords.
docker compose up --build
python scripts/demo.py
```

PowerShell supports `Copy-Item .env.example .env`. The quick start uses persistent H2 in Oracle compatibility mode; this is **not evidence of Oracle runtime compatibility**. Java 21 and Maven 3.9+ can run the same demo with `mvn verify` then `mvn spring-boot:run`; export the two passwords first.

The standard-library Python demo client uploads both example CSVs, starts reconciliation and asserts one result for each of the five outcome types. No Python packages are needed for this script. The application itself is Java.

## Run with Oracle

Add `ORACLE_PASSWORD` to `.env`: 12–64 alphanumeric/underscore characters, starting with a letter. Use a disposable local demo password different from real credentials. Docker must have enough resources for the Oracle image.

```sh
docker compose -f compose.oracle.yaml up --build
```

This starts Oracle Database Free and creates a dedicated `portfolio` schema inside `FREEPDB1`. Flyway runs the same migration through the Oracle JDBC driver. The setup runs on database startup and creates the user only when absent. Existing volumes retain their credentials; changing `.env` alone does not rotate them.

To run integration tests against that Oracle instance from your shell:

```sh
export TEST_DATABASE_URL='jdbc:oracle:thin:@localhost:1521/FREEPDB1'
export TEST_DATABASE_USER=portfolio
export TEST_DATABASE_PASSWORD='your-local-oracle-password'
mvn verify
```

In PowerShell use `$env:TEST_DATABASE_URL='...'`, and similarly for the other values. Use a disposable test schema: tests insert data. Oracle execution and Docker startup were not available in the authoring environment; this path must be verified before claiming Oracle-tested status. The `latest` Oracle image tag is intentionally a setup starting point; record and pin the digest after that validation.

## API

All business endpoints require the `admin` Basic identity. The `member` identity is intentionally denied access to imports and reconciliation.

| Method | Endpoint | Behavior |
|---|---|---|
| POST | `/api/imports/INTERNAL` or `/api/imports/PROVIDER` | Multipart `file` and `Idempotency-Key` header |
| POST | `/api/reconciliations` | JSON `internalBatchId`, `providerBatchId` |
| GET | `/api/reconciliations/{id}/results` | Optional `status`, `limit` (1–100), `offset` |

[OpenAPI specification](src/main/resources/static/openapi.yaml), served at `/openapi.yaml`. `/actuator/health` is public.

CSV header, in this order:

```csv
account,reference,currency,amount
DEMO-001,INV-001,EUR,125.50
```

The seed account is `DEMO-001`; currencies are EUR, USD and GBP. Imports accept up to 10,000 rows and 2,000,000 bytes. Quoted CSV fields are supported. Unknown accounts, invalid amounts, unsupported currencies and malformed records reject the whole import. UTF-8 input without a BOM is expected. Signed amounts represent credits/debits; this is not a currency-conversion engine.

## Matching rules

For each business key, more than one row on either side produces `DUPLICATE`, even if the summed values agree. Otherwise, an absent internal record produces `MISSING_INTERNAL`; an absent provider record produces `MISSING_PROVIDER`; unequal values produce `AMOUNT_MISMATCH`; equal values produce `MATCHED`. Duplicate classification takes precedence over missing-side classification. Reports include counts and totals for investigation.

See [database design](docs/database-design.md) for the ER diagram and normalization decisions, and [Oracle query-plan exercise](benchmarks/oracle-plan.sql) for an executable indexing investigation. No performance numbers are claimed without measurements.

## Tests and deployment

`mvn verify` covers all five outcomes, retry behavior, atomic rejection, quoted CSV, currency separation, role enforcement and validation using H2. GitHub Actions also builds the Docker image. See [verification](docs/verification.md) and [AWS deployment](docs/aws-deployment.md).

## Tradeoffs and next steps

This is a bounded batch service, not a financial settlement system. Accounts and currencies are seeded through migrations. Matching aggregates in SQL and retains at most 20,000 distinct keys in memory per run. Result inserts are deliberately straightforward; benchmark and batch them if larger imports are introduced. Concurrent requests using the same new import key may receive a database-conflict 409; a retry then returns the completed import.

The demo has two environment-configured identities, uses Basic authentication, and does not include registration or password reset. Use localhost, an encrypted SSM tunnel, or HTTPS. Revisit CSRF protections before a browser client caches Basic credentials. The AWS single-host demo uses H2; the Oracle Compose configuration is a separate local demonstration, not a managed AWS Oracle deployment.

## Interview walkthrough

Run the demo, open the CSVs, explain why a duplicate total is not an exact match, inspect the normalized schema, then compare Oracle execution plans. Discuss idempotency under concurrent imports and why decimal arithmetic matters.
