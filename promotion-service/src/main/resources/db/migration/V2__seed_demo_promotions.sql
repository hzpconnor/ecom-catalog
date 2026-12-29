-- Demo promotion and coupon template from ecom-contracts/demo-data.md. Idempotent, and no events are
-- published. The contract file lost its Chinese text, so the names are ASCII English.
insert into promotions (id, name, type, threshold_cents, discount_cents, discount_percent, scope_type,
                        scope_category_id, priority, status, start_at, end_at, created_at, updated_at) values
    ('55555555-5555-4555-8555-555555555501', 'Save 50 on 500', 'FULL_REDUCTION', 50000, 5000, null, 'ALL',
     null, 10, 'ACTIVE', '2026-01-01T00:00:00Z', '2030-01-01T00:00:00Z', now(), now())
on conflict (id) do nothing;

insert into coupon_templates (id, code, name, type, threshold_cents, discount_cents, discount_percent,
                             total_quantity, claimed_count, per_user_limit, status, start_at, end_at,
                             created_at, updated_at) values
    ('66666666-6666-4666-8666-666666666601', 'WELCOME50', 'Welcome coupon', 'FIXED_OFF', 20000, 5000, null,
     1000, 0, 1, 'ACTIVE', '2026-01-01T00:00:00Z', '2030-01-01T00:00:00Z', now(), now())
on conflict (id) do nothing;
