-- Demo catalogue from ecom-contracts/demo-data.md. Idempotent, and no events are published.
-- The contract file lost its Chinese text (it literally contains question marks), so the names and
-- specs below are the ASCII equivalents of the intended values; the identifiers are the contract.
insert into categories (id, parent_id, name, slug, sort_order, status, created_at, updated_at) values
    ('11111111-1111-4111-8111-111111111101', null, 'Digital', 'digital', 10, 'ACTIVE', now(), now()),
    ('11111111-1111-4111-8111-111111111102', null, 'Apparel', 'apparel', 20, 'ACTIVE', now(), now())
on conflict (id) do nothing;

insert into products (id, title, subtitle, description, category_id, status, main_image_base_key, created_at, updated_at) values
    ('22222222-2222-4222-8222-222222222201', 'Smartphone X1', '6.7 inch display, 5000 mAh battery',
     'The X1 is the current flagship phone of the demo catalogue.', '11111111-1111-4111-8111-111111111101',
     'ACTIVE', null, now(), now()),
    ('22222222-2222-4222-8222-222222222202', 'Wireless Headphones A2', 'Active noise cancelling',
     'Over-ear headphones with active noise cancelling and 30 hours of battery life.',
     '11111111-1111-4111-8111-111111111101', 'ACTIVE', null, now(), now()),
    ('22222222-2222-4222-8222-222222222203', 'Cotton T-Shirt', '100 percent combed cotton',
     'Plain white t-shirt made of combed cotton, machine washable.',
     '11111111-1111-4111-8111-111111111102', 'ACTIVE', null, now(), now())
on conflict (id) do nothing;

insert into skus (id, product_id, sku_code, specs, status, created_at, updated_at) values
    ('33333333-3333-4333-8333-333333333301', '22222222-2222-4222-8222-222222222201', 'X1-BLK-256',
     '{"color":"black","storage":"256G"}', 'ACTIVE', now(), now()),
    ('33333333-3333-4333-8333-333333333302', '22222222-2222-4222-8222-222222222201', 'X1-WHT-512',
     '{"color":"white","storage":"512G"}', 'ACTIVE', now(), now()),
    ('33333333-3333-4333-8333-333333333303', '22222222-2222-4222-8222-222222222202', 'A2-STD',
     '{"version":"standard"}', 'ACTIVE', now(), now()),
    ('33333333-3333-4333-8333-333333333304', '22222222-2222-4222-8222-222222222203', 'TEE-M-WHT',
     '{"size":"M","color":"white"}', 'ACTIVE', now(), now()),
    ('33333333-3333-4333-8333-333333333305', '22222222-2222-4222-8222-222222222203', 'TEE-L-WHT',
     '{"size":"L","color":"white"}', 'ACTIVE', now(), now())
on conflict (id) do nothing;
