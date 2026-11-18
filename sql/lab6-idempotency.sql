create table if not exists modweave.idempotency_requests (
    scope text not null,
    request_key varchar(128) not null,
    request_hash char(64) not null,
    response_json text not null default '',
    created_at timestamptz not null default current_timestamp,
    primary key(scope, request_key)
);
