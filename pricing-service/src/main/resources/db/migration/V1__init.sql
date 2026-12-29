create table sku_prices (
    sku_id uuid primary key,
    price_cents bigint not null,
    currency varchar(3) not null default 'CNY',
    updated_at timestamptz not null default now(),
    constraint chk_sku_prices_price_cents check (price_cents >= 0)
);

create table price_history (
    id uuid primary key,
    sku_id uuid not null,
    price_cents bigint not null,
    currency varchar(3) not null,
    changed_by varchar(120),
    effective_at timestamptz not null default now()
);

create index idx_price_history_sku on price_history (sku_id, effective_at desc);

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
