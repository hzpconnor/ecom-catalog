-- Localizes the display names of the seeded demo data to the values of
-- ecom-contracts/demo-data.md. Every statement updates one fixed identifier to the same
-- value, so the migration is idempotent. No identifier, slug, SKU code, price, quantity or
-- timestamp is touched and no event is published, so consumers never see this change.

-- Categories
update categories set name = '数码' where id = '11111111-1111-4111-8111-111111111101';
update categories set name = '服饰' where id = '11111111-1111-4111-8111-111111111102';

-- Products: the contract does not spell out the description, it only requires a short
-- Chinese one, so the texts below were written for this seed.
update products set title = '智能手机 X1', description = '演示目录中的智能手机 X1。' where id = '22222222-2222-4222-8222-222222222201';
update products set title = '无线耳机 A2', description = '无线耳机 A2，支持主动降噪。' where id = '22222222-2222-4222-8222-222222222202';
update products set title = '纯棉 T 恤', description = '纯棉 T 恤，可机洗。' where id = '22222222-2222-4222-8222-222222222203';

-- SKU specs
update skus set specs = '{"颜色":"黑色","容量":"256G"}' where id = '33333333-3333-4333-8333-333333333301'; -- X1-BLK-256
update skus set specs = '{"颜色":"白色","容量":"512G"}' where id = '33333333-3333-4333-8333-333333333302'; -- X1-WHT-512
update skus set specs = '{"版本":"标准版"}' where id = '33333333-3333-4333-8333-333333333303'; -- A2-STD
update skus set specs = '{"尺码":"M","颜色":"白色"}' where id = '33333333-3333-4333-8333-333333333304'; -- TEE-M-WHT
update skus set specs = '{"尺码":"L","颜色":"白色"}' where id = '33333333-3333-4333-8333-333333333305'; -- TEE-L-WHT
