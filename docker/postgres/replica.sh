#!/bin/sh
set -eu
if [ ! -s "$PGDATA/PG_VERSION" ]; then
    mkdir -p "$PGDATA"
    chmod 700 "$PGDATA"
    chown postgres:postgres "$PGDATA"
    export PGHOST=postgres PGPORT=5432 PGUSER=mw_replicator PGPASSWORD="$DB_REPLICATION_PASSWORD"
    # The slot retains WAL across a replica restart; -R creates standby.signal.
    su-exec postgres pg_basebackup -D "$PGDATA" -R -X stream -S mirror_slot --checkpoint=fast
    unset PGPASSWORD
fi
exec docker-entrypoint.sh postgres -c hot_standby=on
