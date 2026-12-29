# ecom-catalog

Catalog and user services of the e-commerce platform:

| Module | Database | Purpose |
| --- | --- | --- |
| `user-service` | postgres-b / `user` | profiles and addresses, creates Keycloak users through the admin API, publishes `user.registered` |
| `product-service` | postgres-b / `product` | categories, products, SKUs, images in SeaweedFS, Elasticsearch index `ecom-products`, publishes the catalogue events |
| `pricing-service` | postgres-b / `pricing` | current price per SKU plus history, publishes `price.changed` |
| `promotion-service` | postgres-b / `promotion` | promotions, coupon templates, per-user coupons, authoritative calculation, consumes `order.paid` and `order.cancelled` |

The cross-team contracts live in `ecom-contracts` and are not duplicated here.

## Build and test

    mvn -B verify                                   # all modules, unit tests and integration tests
    mvn -B -pl product-service verify               # one module
    mvn -B -pl product-service package jib:buildTar -DskipTests
    sudo ctr -n k8s.io images import product-service/target/jib-image.tar
    sudo ctr -n k8s.io images rm docker.io/ecom/product-service:latest

Integration tests run on embedded PostgreSQL, Kafka and Redis through
`com.xinxi.ecom.commons.test.AbstractInfraIT`; no Docker is involved.

## Deploy

    scp deploy/<service>.yaml ecs-user:~/
    ssh ecs-user kubectl apply -f ~/<service>.yaml

Every manifest deploys into namespace `ecom-app`, exposes a Service named like the module on
port 8080 and reads its credentials from the secrets created by
`ecom-platform/scripts/bootstrap-app-secrets.sh`.

## Demo data

`V2__*.sql` seeds the fixed identifiers of `ecom-contracts/demo-data.md` idempotently
(`insert ... on conflict do nothing`) and without publishing events.

The contract file lost its Chinese text: it literally contains `?` characters where the names and
specs should be (for example `name ??` for the category with slug `digital`). The seeded values are
therefore the ASCII equivalents of the intended text; the identifiers, slugs and SKU codes are the
contract.

| Contract | Seeded value |
| --- | --- |
| category `...1101`, name `??` | `Digital` |
| category `...1102`, name `??` | `Apparel` |
| product `...2201`, title `???? X1` | `Smartphone X1` |
| product `...2202`, title `???? A2` | `Wireless Headphones A2` |
| product `...2203`, title `?? T ?` | `Cotton T-Shirt` |
| sku `X1-BLK-256`, specs `{"??":"??","??":"256G"}` | `{"color":"black","storage":"256G"}` |
| sku `X1-WHT-512` | `{"color":"white","storage":"512G"}` |
| sku `A2-STD`, specs `{"??":"???"}` | `{"version":"standard"}` |
| sku `TEE-M-WHT`, specs `{"??":"M","??":"??"}` | `{"size":"M","color":"white"}` |
| sku `TEE-L-WHT` | `{"size":"L","color":"white"}` |
| promotion `name ? 500 ? 50` | `Save 50 on 500`, id `55555555-5555-4555-8555-555555555501` |
| coupon template `name ???`, code `WELCOME50` | `Welcome coupon`, id `66666666-6666-4666-8666-666666666601` |

The promotion and coupon template have no identifier in the contract; the two identifiers above
were chosen here so that the seed stays idempotent.
