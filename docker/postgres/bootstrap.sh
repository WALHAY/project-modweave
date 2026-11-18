#!/bin/sh
set -eu
export PGPASSWORD="$DB_PASSWORD" PGUSER="$DB_USER" PGDATABASE="$DB_NAME" PGHOST=postgres
psql -v ON_ERROR_STOP=1 <<'SQL'
\getenv writer_password DB_WRITE_PASSWORD
\getenv reader_password DB_READ_PASSWORD
\getenv replication_password DB_REPLICATION_PASSWORD
SELECT 'CREATE ROLE mw_writer LOGIN' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname='mw_writer') \gexec
SELECT 'CREATE ROLE mw_reader LOGIN' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname='mw_reader') \gexec
SELECT 'CREATE ROLE mw_replicator LOGIN REPLICATION' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname='mw_replicator') \gexec
SELECT format('ALTER ROLE mw_writer PASSWORD %L', :'writer_password') \gexec
SELECT format('ALTER ROLE mw_reader PASSWORD %L', :'reader_password') \gexec
SELECT format('ALTER ROLE mw_replicator PASSWORD %L', :'replication_password') \gexec
ALTER ROLE mw_reader SET default_transaction_read_only = on;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA modweave TO mw_writer, mw_reader;
GRANT ALL ON ALL TABLES IN SCHEMA modweave TO mw_writer;
GRANT ALL ON ALL SEQUENCES IN SCHEMA modweave TO mw_writer;
GRANT SELECT ON ALL TABLES IN SCHEMA modweave TO mw_reader;
ALTER DEFAULT PRIVILEGES IN SCHEMA modweave GRANT ALL ON TABLES TO mw_writer;
ALTER DEFAULT PRIVILEGES IN SCHEMA modweave GRANT SELECT ON TABLES TO mw_reader;
GRANT USAGE ON TYPE modweave.version_status TO mw_writer, mw_reader;
SELECT pg_create_physical_replication_slot('mirror_slot') WHERE NOT EXISTS (SELECT FROM pg_replication_slots WHERE slot_name='mirror_slot');
SQL
# pg_hba.conf is on a named volume, so this also works after a primary restart.
# Only the dedicated non-superuser replication role may use this rule.
psql -v ON_ERROR_STOP=1 <<'SQL'
SELECT format('COPY (SELECT %L) TO PROGRAM %L',
  'host replication mw_replicator all scram-sha-256',
  'cat >> ' || current_setting('hba_file'))
WHERE position('host replication mw_replicator' in pg_read_file(current_setting('hba_file'))) = 0 \gexec
SELECT pg_reload_conf();
SQL
