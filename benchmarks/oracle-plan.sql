-- Run in SQL*Plus against a DISPOSABLE portfolio schema after Flyway migrations.
-- Generates 100,000 synthetic rows outside the API's 10,000-row import limit.
-- Use once per disposable schema. Does not drop production indexes.
SET TIMING ON
INSERT INTO import_batch(id,source,request_key,content_hash,row_count,created_at)
VALUES ('benchmark-batch','INTERNAL','benchmark-key',RPAD('0',64,'0'),100000,SYSTIMESTAMP);
INSERT INTO ledger_transaction(id,batch_id,account_id,reference,currency_code,amount,row_number)
SELECT 'bench-' || LEVEL,'benchmark-batch','demo-account','REF-' || LEVEL,'EUR',12.34,LEVEL
FROM dual CONNECT BY LEVEL <= 100000;
COMMIT;
BEGIN DBMS_STATS.GATHER_TABLE_STATS(USER,'LEDGER_TRANSACTION'); END;
/

EXPLAIN PLAN SET STATEMENT_ID='portfolio_full' FOR
SELECT /*+ FULL(l) */ SUM(amount)
FROM ledger_transaction l
WHERE batch_id='benchmark-batch' AND account_id='demo-account'
  AND reference='REF-50000' AND currency_code='EUR';
SELECT * FROM TABLE(DBMS_XPLAN.DISPLAY(NULL,'portfolio_full','BASIC +COST +PREDICATE'));

EXPLAIN PLAN SET STATEMENT_ID='portfolio_index' FOR
SELECT /*+ INDEX(l ix_ledger_match) */ SUM(amount)
FROM ledger_transaction l
WHERE batch_id='benchmark-batch' AND account_id='demo-account'
  AND reference='REF-50000' AND currency_code='EUR';
SELECT * FROM TABLE(DBMS_XPLAN.DISPLAY(NULL,'portfolio_index','BASIC +COST +PREDICATE'));

-- These are estimated plans, NOT runtime benchmark results.
-- To measure: run both SELECTs without EXPLAIN repeatedly, document warm/cold cache,
-- hardware, DB version, elapsed-time distribution and observed logical reads.
-- Actual cursor stats via DISPLAY_CURSOR need additional V_$ permissions.
-- Compare the unhinted query as well; do not keep hints merely to force a desired plan.
