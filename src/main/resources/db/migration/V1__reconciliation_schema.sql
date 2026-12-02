CREATE TABLE currency (code VARCHAR(3) PRIMARY KEY);
INSERT INTO currency(code) VALUES ('EUR');
INSERT INTO currency(code) VALUES ('USD');
INSERT INTO currency(code) VALUES ('GBP');
CREATE TABLE account (id VARCHAR(36) PRIMARY KEY, code VARCHAR(40) NOT NULL UNIQUE, name VARCHAR(120) NOT NULL);
INSERT INTO account(id,code,name) VALUES ('demo-account','DEMO-001','Synthetic demo account');
CREATE TABLE import_batch (
  id VARCHAR(36) PRIMARY KEY,
  source VARCHAR(12) NOT NULL CHECK (source IN ('INTERNAL','PROVIDER')),
  request_key VARCHAR(100) NOT NULL UNIQUE,
  content_hash VARCHAR(64) NOT NULL,
  row_count NUMBER(10) NOT NULL,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE TABLE ledger_transaction (
  id VARCHAR(36) PRIMARY KEY,
  batch_id VARCHAR(36) NOT NULL REFERENCES import_batch(id),
  account_id VARCHAR(36) NOT NULL REFERENCES account(id),
  reference VARCHAR(100) NOT NULL,
  currency_code VARCHAR(3) NOT NULL REFERENCES currency(code),
  amount NUMBER(18,2) NOT NULL,
  row_number NUMBER(10) NOT NULL,
  CONSTRAINT uq_batch_row UNIQUE(batch_id,row_number)
);
CREATE INDEX ix_ledger_match ON ledger_transaction(batch_id, account_id, reference, currency_code);
CREATE TABLE reconciliation_run (
  id VARCHAR(36) PRIMARY KEY,
  internal_batch_id VARCHAR(36) NOT NULL REFERENCES import_batch(id),
  provider_batch_id VARCHAR(36) NOT NULL REFERENCES import_batch(id),
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT uq_reconcile_pair UNIQUE(internal_batch_id,provider_batch_id)
);
CREATE TABLE reconciliation_result (
  id VARCHAR(36) PRIMARY KEY,
  run_id VARCHAR(36) NOT NULL REFERENCES reconciliation_run(id),
  account_id VARCHAR(36) NOT NULL REFERENCES account(id),
  reference VARCHAR(100) NOT NULL,
  currency_code VARCHAR(3) NOT NULL REFERENCES currency(code),
  status VARCHAR(24) NOT NULL CHECK (status IN ('MATCHED','DUPLICATE','AMOUNT_MISMATCH','MISSING_INTERNAL','MISSING_PROVIDER')),
  internal_count NUMBER(10) NOT NULL,
  provider_count NUMBER(10) NOT NULL,
  internal_amount NUMBER(24,2),
  provider_amount NUMBER(24,2)
);
CREATE INDEX ix_result_status ON reconciliation_result(run_id,status,reference,id);
