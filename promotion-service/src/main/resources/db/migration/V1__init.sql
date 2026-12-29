create table promotions (
    id uuid primary key,
    name varchar(120) not null,
    type varchar(20) not null,
    threshold_cents bigint not null default 0,
    discount_cents bigint,
    discount_percent integer,
    scope_type varchar(20) not null default 'ALL',
    scope_category_id uuid,
    priority integer not null default 0,
    status varchar(20) not null default 'ACTIVE',
    start_at timestamptz not null,
    end_at timestamptz not null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint chk_promotions_type check (type in ('FULL_REDUCTION', 'PERCENT_OFF')),
    constraint chk_promotions_scope_type check (scope_type in ('ALL', 'CATEGORY')),
    constraint chk_promotions_status check (status in ('ACTIVE', 'INACTIVE')),
    constraint chk_promotions_threshold check (threshold_cents >= 0),
    constraint chk_promotions_discount_cents check (discount_cents is null or discount_cents >= 0),
    constraint chk_promotions_discount_percent
        check (discount_percent is null or (discount_percent between 1 and 99)),
    constraint chk_promotions_window check (end_at > start_at)
);

create index idx_promotions_active_window on promotions (status, start_at, end_at);

create table coupon_templates (
    id uuid primary key,
    code varchar(32) not null,
    name varchar(120) not null,
    type varchar(20) not null,
    threshold_cents bigint not null default 0,
    discount_cents bigint,
    discount_percent integer,
    total_quantity integer,
    claimed_count integer not null default 0,
    per_user_limit integer not null default 1,
    status varchar(20) not null default 'ACTIVE',
    start_at timestamptz not null,
    end_at timestamptz not null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint uq_coupon_templates_code unique (code),
    constraint chk_coupon_templates_type check (type in ('FIXED_OFF', 'PERCENT_OFF', 'FULL_REDUCTION')),
    constraint chk_coupon_templates_status check (status in ('ACTIVE', 'INACTIVE')),
    constraint chk_coupon_templates_threshold check (threshold_cents >= 0),
    constraint chk_coupon_templates_discount_cents
        check (discount_cents is null or discount_cents >= 0),
    constraint chk_coupon_templates_discount_percent
        check (discount_percent is null or (discount_percent between 1 and 99)),
    constraint chk_coupon_templates_total_quantity
        check (total_quantity is null or total_quantity >= 1),
    constraint chk_coupon_templates_claimed_count check (claimed_count >= 0),
    constraint chk_coupon_templates_per_user_limit check (per_user_limit >= 1),
    constraint chk_coupon_templates_window check (end_at > start_at)
);

create index idx_coupon_templates_status on coupon_templates (status, created_at desc);

create table user_coupons (
    id uuid primary key,
    template_id uuid not null,
    code varchar(32) not null,
    user_id uuid not null,
    status varchar(20) not null default 'AVAILABLE',
    order_id uuid,
    claimed_at timestamptz not null default now(),
    reserved_at timestamptz,
    used_at timestamptz,
    version integer not null default 0,
    constraint fk_user_coupons_template foreign key (template_id) references coupon_templates (id),
    constraint chk_user_coupons_status
        check (status in ('AVAILABLE', 'RESERVED', 'REDEEMED', 'RELEASED', 'EXPIRED'))
);

create index idx_user_coupons_user_status on user_coupons (user_id, status, claimed_at desc);
create index idx_user_coupons_user_code on user_coupons (user_id, code);
create index idx_user_coupons_order_status on user_coupons (order_id, status);
create index idx_user_coupons_reserved_at on user_coupons (status, reserved_at);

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
