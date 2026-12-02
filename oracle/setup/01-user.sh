#!/bin/bash
set -euo pipefail
# Local demo only. A dedicated schema avoids putting application tables in SYSTEM.
[[ "$ORACLE_PWD" =~ ^[A-Za-z][A-Za-z0-9_]{11,63}$ ]] || { echo "ORACLE_PWD must be 12-64 alphanumeric/underscore characters, starting with a letter"; exit 1; }
sqlplus -s / as sysdba <<SQL
WHENEVER SQLERROR EXIT SQL.SQLCODE
ALTER SESSION SET CONTAINER=FREEPDB1;
DECLARE n NUMBER;
BEGIN
  SELECT COUNT(*) INTO n FROM dba_users WHERE username='PORTFOLIO';
  IF n=0 THEN
    EXECUTE IMMEDIATE 'CREATE USER portfolio IDENTIFIED BY "$ORACLE_PWD"';
    EXECUTE IMMEDIATE 'GRANT CREATE SESSION, CREATE TABLE, CREATE SEQUENCE TO portfolio';
    EXECUTE IMMEDIATE 'ALTER USER portfolio QUOTA 200M ON USERS';
  END IF;
END;
/
EXIT
SQL
