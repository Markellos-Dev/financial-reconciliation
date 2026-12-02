# Database design

```mermaid
erDiagram
  ACCOUNT ||--o{ LEDGER_TRANSACTION : owns
  CURRENCY ||--o{ LEDGER_TRANSACTION : denominates
  IMPORT_BATCH ||--o{ LEDGER_TRANSACTION : contains
  IMPORT_BATCH ||--o{ RECONCILIATION_RUN : compares
  RECONCILIATION_RUN ||--o{ RECONCILIATION_RESULT : produces
  ACCOUNT ||--o{ RECONCILIATION_RESULT : identifies
  CURRENCY ||--o{ RECONCILIATION_RESULT : denominates
```

The account name lives in `account`, not on every transaction. Currency codes have a reference table with foreign keys. Batch metadata is stored once per import. Transactions reference those entities; `(batch_id,row_number)` is unique, while repeated business references are preserved for duplicate detection. Each table has a primary key and fields depend on that entity's key rather than another non-key attribute.

Results are deliberate snapshots: their counts and aggregate amounts preserve the outcome of an immutable run. They are derived data, retained so an investigation can be reproduced without recomputing the original comparison. There are no update/delete transaction endpoints.

`ix_ledger_match(batch_id, account_id, reference, currency_code)` helps bounded-batch lookups and grouping. `ix_result_status(run_id,status,reference,id)` supports status-filtered reports. The optimizer may choose a table scan for tiny datasets; an index is not automatically faster. Measure with representative volumes and record the actual plan.

Amounts are `NUMBER(18,2)`. Aggregate columns use `NUMBER(24,2)` so totals of up to 10,000 maximum-size inputs fit. Inputs prohibit exponent notation and excess fractional precision; no implicit rounding is performed. Different currencies are grouped separately.

Flyway is the only schema initializer. Production migrations should be append-only. The Oracle user has schema-level create permissions for this demo; a larger deployment should separate migration and runtime credentials.
