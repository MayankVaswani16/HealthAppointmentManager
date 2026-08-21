-- One-time local database setup.
--
-- Run with your own postgres superuser credentials; this file contains no
-- secret of yours. psql will prompt for the postgres password in your terminal:
--
--   & "C:\Program Files\PostgreSQL\17\bin\psql.exe" -U postgres -f scripts\setup-db.sql
--
-- The clinic role password below is a LOCAL DEVELOPMENT value only. Production
-- credentials come from environment variables and are never committed.

SELECT 'Creating role clinic' AS step;
DO
$do$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_catalog.pg_roles WHERE rolname = 'clinic') THEN
        CREATE ROLE clinic WITH LOGIN PASSWORD 'clinic';
    END IF;
END
$do$;

SELECT 'Creating databases' AS step;
-- CREATE DATABASE cannot run inside a DO block, so these may warn if the
-- database already exists. That is harmless.
\set ON_ERROR_STOP off
CREATE DATABASE clinic      OWNER clinic;
CREATE DATABASE clinic_test OWNER clinic;
\set ON_ERROR_STOP on

-- The schema uses btree_gist (exclusion constraints) and pgcrypto
-- (gen_random_uuid). Creating extensions requires superuser, so we do it here
-- rather than from the application role at migration time.
\connect clinic
CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS btree_gist;
GRANT ALL ON SCHEMA public TO clinic;

\connect clinic_test
CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS btree_gist;
GRANT ALL ON SCHEMA public TO clinic;

SELECT 'Done. Databases clinic and clinic_test are ready.' AS step;
