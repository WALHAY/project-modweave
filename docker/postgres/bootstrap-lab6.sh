#!/bin/sh
set -eu
export PGPASSWORD="$DB_PASSWORD" PGUSER="$DB_USER" PGDATABASE="$DB_NAME" PGHOST=postgres
psql -v ON_ERROR_STOP=1 <<'SQL'
\getenv identity_password IDENTITY_DB_PASSWORD
\getenv catalog_password CATALOG_DB_PASSWORD
\getenv community_password COMMUNITY_DB_PASSWORD
\getenv reader_password DB_READ_PASSWORD
\getenv replication_password DB_REPLICATION_PASSWORD
SELECT format('CREATE ROLE %I LOGIN',r) FROM unnest(ARRAY[
  'mw_identity_writer','mw_identity_reader','mw_catalog_writer','mw_catalog_reader',
  'mw_community_writer','mw_community_reader']) AS r
WHERE NOT EXISTS(SELECT FROM pg_roles WHERE rolname=r) \gexec
SELECT 'CREATE ROLE mw_replicator LOGIN REPLICATION' WHERE NOT EXISTS(SELECT FROM pg_roles WHERE rolname='mw_replicator') \gexec
SELECT format('ALTER ROLE mw_identity_writer PASSWORD %L', :'identity_password') \gexec
SELECT format('ALTER ROLE mw_catalog_writer PASSWORD %L', :'catalog_password') \gexec
SELECT format('ALTER ROLE mw_community_writer PASSWORD %L', :'community_password') \gexec
SELECT format('ALTER ROLE %I PASSWORD %L',r,:'reader_password') FROM unnest(ARRAY['mw_identity_reader','mw_catalog_reader','mw_community_reader']) AS r \gexec
SELECT format('ALTER ROLE mw_replicator PASSWORD %L', :'replication_password') \gexec
ALTER ROLE mw_identity_reader SET default_transaction_read_only=on;
ALTER ROLE mw_catalog_reader SET default_transaction_read_only=on;
ALTER ROLE mw_community_reader SET default_transaction_read_only=on;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA modweave TO mw_identity_writer,mw_identity_reader,mw_catalog_writer,mw_catalog_reader,mw_community_writer,mw_community_reader;
GRANT SELECT,INSERT,UPDATE,DELETE ON modweave.users TO mw_identity_writer;
GRANT SELECT ON modweave.users TO mw_identity_reader;
GRANT SELECT,INSERT,UPDATE,DELETE ON modweave.games,modweave.categories,modweave.mods,modweave.mod_versions,modweave.mod_files,modweave.mods_categories,modweave.storage_cleanup_tasks TO mw_catalog_writer;
GRANT SELECT ON modweave.games,modweave.categories,modweave.mods,modweave.mod_versions,modweave.mod_files,modweave.mods_categories,modweave.storage_cleanup_tasks TO mw_catalog_reader;
GRANT SELECT,INSERT,UPDATE,DELETE ON modweave.comments,modweave.collections,modweave.collections_mods,modweave.idempotency_requests TO mw_community_writer;
GRANT SELECT ON modweave.comments,modweave.collections,modweave.collections_mods,modweave.idempotency_requests TO mw_community_reader;
SELECT pg_create_physical_replication_slot('mirror_slot') WHERE NOT EXISTS(SELECT FROM pg_replication_slots WHERE slot_name='mirror_slot');
SELECT format('COPY (SELECT %L) TO PROGRAM %L','host replication mw_replicator all scram-sha-256', 'cat >> ' || current_setting('hba_file'))
WHERE position('host replication mw_replicator' in pg_read_file(current_setting('hba_file')))=0 \gexec
SELECT pg_reload_conf();
SQL
