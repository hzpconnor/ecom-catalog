create table users (
    id uuid primary key,
    email varchar(254) not null,
    display_name varchar(64) not null,
    phone varchar(32),
    status varchar(20) not null default 'ACTIVE',
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint chk_users_status check (status in ('ACTIVE', 'DISABLED'))
);

-- Registration rejects a duplicate email case insensitively; the index makes the database the
-- authority when two registrations race each other.
create unique index ux_users_email on users (lower(email));

create table addresses (
    id uuid primary key,
    user_id uuid not null,
    recipient_name varchar(64) not null,
    phone varchar(32) not null,
    province varchar(64) not null,
    city varchar(64) not null,
    district varchar(64) not null,
    detail varchar(255) not null,
    postal_code varchar(16),
    is_default boolean not null default false,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index idx_addresses_user on addresses (user_id);

-- Transactional outbox and consumer idempotency, from ecom-commons OutboxSchema.
create table if not exists outbox_events (
    id uuid primary key,
    topic varchar(120) not null,
    event_type varchar(120) not null,
    aggregate_id uuid not null,
    version integer not null default 1,
    payload text not null,
    status varchar(20) not null default 'PENDING',
    trace_id varchar(64),
    attempts integer not null default 0,
    created_at timestamptz not null default now(),
    sent_at timestamptz
);

create index if not exists idx_outbox_events_pending
    on outbox_events (created_at)
    where status = 'PENDING';

create table if not exists processed_events (
    consumer_group varchar(120) not null,
    event_id uuid not null,
    processed_at timestamptz not null default now(),
    primary key (consumer_group, event_id)
);
