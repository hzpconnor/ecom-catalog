-- Localizes the display names of the seeded demo data to the values of
-- ecom-contracts/demo-data.md. Every statement updates one fixed identifier to the same
-- value, so the migration is idempotent. No identifier, slug, SKU code, price, quantity or
-- timestamp is touched and no event is published, so consumers never see this change.

-- The identifiers are the stable ones of V2__seed_demo_promotions.sql.
update promotions set name = '满 500 减 50' where id = '55555555-5555-4555-8555-555555555501';
update coupon_templates set name = '新人券' where id = '66666666-6666-4666-8666-666666666601'; -- code WELCOME50
