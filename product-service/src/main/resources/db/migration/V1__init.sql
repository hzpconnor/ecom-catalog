create table categories (
    id uuid primary key,
    parent_id uuid,
    name varchar(64) not null,
    slug varchar(64) not null,
    sort_order integer not null default 0,
    status varchar(20) not null default 'ACTIVE',
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint uq_categories_slug unique (slug)
);

create index idx_categories_parent on categories (parent_id, sort_order);

create table products (
    id uuid primary key,
    title varchar(200) not null,
    subtitle varchar(300),
    description varchar(5000),
    category_id uuid not null,
    status varchar(20) not null default 'DRAFT',
    main_image_base_key varchar(120),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint fk_products_category foreign key (category_id) references categories (id)
);

create index idx_products_category_status on products (category_id, status);
create index idx_products_status_created on products (status, created_at desc);

create table skus (
    id uuid primary key,
    product_id uuid not null,
    sku_code varchar(64) not null,
    specs varchar(4000) not null default '{}',
    status varchar(20) not null default 'ACTIVE',
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint uq_skus_sku_code unique (sku_code),
    constraint fk_skus_product foreign key (product_id) references products (id) on delete cascade
);

create index idx_skus_product on skus (product_id);

create table product_images (
    id uuid primary key,
    product_id uuid not null,
    sku_id uuid,
    role varchar(20) not null,
    base_key varchar(120) not null,
    original_ext varchar(8) not null,
    content_type varchar(60) not null,
    width integer not null,
    height integer not null,
    size_bytes bigint not null,
    sort_order integer not null default 0,
    created_at timestamptz not null default now(),
    constraint fk_product_images_product foreign key (product_id) references products (id) on delete cascade
);

create index idx_product_images_product on product_images (product_id, sort_order);
create index idx_product_images_sku on product_images (sku_id);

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
