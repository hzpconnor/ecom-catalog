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
`com.xinxi.ecom.commons.test.AbstractInfraIT`; no Docker is involved. The parent POM and
`ecom-commons` are resolved from the local Maven repository, so `ecom-platform` must be installed
once (`mvn -B install`) before the first build.

## Deploy

    scp deploy/<service>.yaml ecs-user:~/
    ssh ecs-user kubectl apply -f ~/<service>.yaml

Every manifest deploys into namespace `ecom-app`, exposes a Service named like the module on
port 8080 and reads its credentials from the secrets created by
`ecom-platform/scripts/bootstrap-app-secrets.sh`.

## Demo data

`V2__*.sql` seeds the fixed identifiers of `ecom-contracts/demo-data.md` idempotently
(`insert ... on conflict do nothing`) and without publishing events.
`V3__localize_demo_names.sql` then updates the display names to the Chinese values of the contract:
category names, product titles and descriptions, SKU `specs` keys and values, the promotion name and
the coupon template name. Identifiers, slugs, SKU codes, prices, quantities and timestamps are not
touched, and the update publishes no event, so consumers never see it.

`V2` stays byte identical because it is already applied in the cluster (Flyway checksum). The short
Chinese product descriptions are not spelled out in the contract ("Products carry a short Chinese
description") and were written for this seed. Product subtitles are not part of the contract either
and keep the values of `V2`.

The promotion and coupon template identifiers are not fixed by the contract, so the seed uses stable
ones:

| Kind | Identifier |
| --- | --- |
| promotion | `55555555-5555-4555-8555-555555555501` |
| coupon template | `66666666-6666-4666-8666-666666666601` (code `WELCOME50`) |

## Contract deviations and documented choices

Reported to the architecture team; the contracts themselves were not changed.

| Topic | Behaviour |
| --- | --- |
| `Events.ProductChanged` | The payload of `product.created`, `product.updated` and `product.status-changed` uses the field name `mainImageBaseKey` of `com.xinxi.ecom.commons.event.Events`, which is what `events.md` documents. The shared record was used as required. |
| Catalogue events of a new product | `POST /api/v1/admin/products` publishes `product.created` and one `sku.created` per SKU, so that `inventory-service.catalog` can create the stock rows. |
| Public product detail | `GET /api/v1/products/{productId}` answers 404 `PRODUCT_NOT_FOUND` for a product that is not ACTIVE; `GET /api/v1/admin/products/{productId}` returns every status. |
| Just-in-time profiles | `GET /api/v1/users/me` and `PUT /api/v1/users/me` create the profile of an authenticated Keycloak user that has no local row yet (email from the `email` claim, display name from `name`, then `preferred_username`, then the local part of the email, status ACTIVE). The insert is idempotent under concurrent first calls and publishes no `user.registered` event; the internal endpoints keep answering 404 and the registration flow is unchanged. |
| Catalogue search | `GET /api/v1/products?q=` requires every term of the query to occur in the same indexed field (`multi_match` with `operator: and`), because the standard analyzer splits CJK into single characters and the OR default matched unrelated products. An exact SKU code still matches through a case insensitive `term` on `skuCodes`. No analyzer plugin and no index mapping change, so no reindex is needed. |
| SKU specs column | `skus.specs` is a `varchar` holding the JSON object instead of `jsonb`, so that the service maps it with the Jackson 3 mapper of the platform. |
| Image objects | Deleting an image row never deletes the objects: the keys are content addressed and may be shared by several products. |
| WebP uploads | The original variant is re-encoded when a WebP encoder is available; otherwise the EXIF and XMP chunks are stripped from the container. `list.jpg` and `thumb.jpg` are always re-encoded. |
| Error codes beyond the contract | `METHOD_NOT_ALLOWED` (405) and `UNSUPPORTED_MEDIA_TYPE` (415) in the four catalog services and `DUPLICATE_CATEGORY_SLUG` (409) in product-service are now listed in `api/*.yaml`. Malformed path or query parameters answer 400 `VALIDATION_ERROR` instead of the 500 of the generic handler. |
| Pagination | `size` above 100 is rejected with 400 `VALIDATION_ERROR` instead of being clamped. `sort` accepts only the fields that the endpoint lists in `api/*.yaml`. |
| Null fields | Null properties are omitted from responses (the `non_null` inclusion of ecom-commons), not rendered as `null`. |
| Coupon release | `RESERVED -> RELEASED` (with `coupon.released`) and `RELEASED -> AVAILABLE` happen in one transaction, so a released coupon can be used again and `RELEASED` is never observable. |
| Keycloak role assignment | The `ecom-backend` service account only has `manage-users` and `view-users`, so `GET /admin/realms/{realm}/roles/{name}` answers 403. The role is taken from the role mappings of the new user or from `role-mappings/realm/available`. |
| Keycloak profile | `firstName` and `lastName` are split on the first whitespace; a single token becomes `firstName` plus the last name `User`. Registered users are created with `emailVerified: true`. |
