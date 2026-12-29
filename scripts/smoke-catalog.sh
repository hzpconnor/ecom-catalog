#!/usr/bin/env bash
# smoke-catalog.sh - post deployment smoke test of the four catalog services.
#
# Runs on the ECS control plane host (admin kubeconfig, ~/ecom-secrets) and talks to the
# ClusterIPs of the services in namespace ecom-app. It never prints a secret or a token.
#
#   ./smoke-catalog.sh
set -uo pipefail

NS=ecom-app
KC_SVC=$(kubectl -n ecom-platform get svc keycloak -o jsonpath='{.spec.clusterIP}')
SECRET=$(grep "^ecom-backend:" "$HOME/ecom-secrets/ecom-oauth-clients" | cut -d: -f2-)
TOKEN=$(curl -s -X POST "http://$KC_SVC:8080/realms/ecom/protocol/openid-connect/token" \
  -d grant_type=client_credentials -d client_id=ecom-backend --data-urlencode "client_secret=$SECRET" \
  | python3 -c "import sys,json;print(json.load(sys.stdin)['access_token'])")
AUTH="Authorization: Bearer $TOKEN"

ip() { kubectl -n "$NS" get svc "$1" -o jsonpath='{.spec.clusterIP}'; }
USER_SVC=$(ip user-service); PRODUCT_SVC=$(ip product-service)
PRICING_SVC=$(ip pricing-service); PROMOTION_SVC=$(ip promotion-service)

step() { printf '\n== %s ==\n' "$1"; }
show() { printf '%s\n' "$1" | head -c "${2:-400}"; printf '\n'; }

step "pods"
kubectl -n "$NS" get pods

step "readiness"
for svc in "$USER_SVC" "$PRODUCT_SVC" "$PRICING_SVC" "$PROMOTION_SVC"; do
  printf '%s %s\n' "$svc" "$(curl -s -o /dev/null -w '%{http_code}' "http://$svc:8080/actuator/health/readiness")"
done

step "register a user (anonymous)"
EMAIL="smoke-$(date +%s)@example.com"
PASSWORD="Smoke$(head -c 12 /dev/urandom | LC_ALL=C tr -dc 'A-Za-z0-9')"
REGISTER=$(curl -s -w '\n%{http_code}' -X POST "http://$USER_SVC:8080/api/v1/users" -H 'Content-Type: application/json' \
  -d "{\"email\":\"$EMAIL\",\"password\":\"$PASSWORD\",\"displayName\":\"Smoke Tester\",\"phone\":\"13800000000\"}")
show "$REGISTER" 400
USER_ID=$(printf '%s' "$REGISTER" | head -1 | python3 -c "import sys,json;print(json.load(sys.stdin)['userId'])" 2>/dev/null || echo "")

step "the same email again"
curl -s -o /dev/null -w 'HTTP %{http_code}\n' -X POST "http://$USER_SVC:8080/api/v1/users" -H 'Content-Type: application/json' \
  -d "{\"email\":\"$EMAIL\",\"password\":\"$PASSWORD\",\"displayName\":\"Smoke Tester\"}"

step "the Keycloak user exists and has the role customer"
KC_USER=$(curl -s -H "$AUTH" "http://$KC_SVC:8080/admin/realms/ecom/users?email=$EMAIL")
printf '%s\n' "$KC_USER" | python3 -c "import sys,json;d=json.load(sys.stdin);print('keycloak users found:',len(d));print('id matches:', d and d[0]['id']=='$USER_ID');print('firstName/lastName:', d[0].get('firstName'), '/', d[0].get('lastName'))" 2>/dev/null
KC_ID=$(printf '%s' "$KC_USER" | python3 -c "import sys,json;print(json.load(sys.stdin)[0]['id'])" 2>/dev/null || echo "")
curl -s -H "$AUTH" "http://$KC_SVC:8080/admin/realms/ecom/users/$KC_ID/role-mappings/realm" \
  | python3 -c "import sys,json;print('realm roles:',[r['name'] for r in json.load(sys.stdin)])" 2>/dev/null

step "internal user lookup"
curl -s -w '\nHTTP %{http_code}\n' "http://$USER_SVC:8080/internal/v1/users/$USER_ID" | head -c 300

step "categories (anonymous)"
curl -s "http://$PRODUCT_SVC:8080/api/v1/categories" | head -c 300

step "products (anonymous)"
curl -s "http://$PRODUCT_SVC:8080/api/v1/products?size=3" | head -c 500

step "product detail (anonymous)"
curl -s "http://$PRODUCT_SVC:8080/api/v1/products/22222222-2222-4222-8222-222222222201" | head -c 500

step "sku summaries (anonymous)"
curl -s -X POST "http://$PRODUCT_SVC:8080/api/v1/products/summaries" -H 'Content-Type: application/json' \
  -d '{"skuIds":["33333333-3333-4333-8333-333333333301","33333333-3333-4333-8333-333333333399"]}' | head -c 400

step "single price (anonymous)"
curl -s "http://$PRICING_SVC:8080/api/v1/prices/skus/33333333-3333-4333-8333-333333333301"

step "batch prices (anonymous)"
curl -s -X POST "http://$PRICING_SVC:8080/api/v1/prices/skus:batch" -H 'Content-Type: application/json' \
  -d '{"skuIds":["33333333-3333-4333-8333-333333333301","33333333-3333-4333-8333-333333333302","33333333-3333-4333-8333-333333333399"]}'

step "promotion calculation (no coupon)"
curl -s -X POST "http://$PROMOTION_SVC:8080/api/v1/promotions/calculate" -H "$AUTH" -H 'Content-Type: application/json' \
  -d '{"items":[{"skuId":"33333333-3333-4333-8333-333333333301","categoryId":"11111111-1111-4111-8111-111111111101","quantity":2,"unitPriceCents":499900},{"skuId":"33333333-3333-4333-8333-333333333304","categoryId":"11111111-1111-4111-8111-111111111102","quantity":1,"unitPriceCents":9900}]}'

step "coupon claim"
CLAIM=$(curl -s -w '\n%{http_code}' -X POST "http://$PROMOTION_SVC:8080/api/v1/promotions/coupons/claim" -H "$AUTH" -H 'Content-Type: application/json' -d '{"code":"WELCOME50"}')
show "$CLAIM" 400

step "coupon claim again (per user limit)"
curl -s -o /dev/null -w 'HTTP %{http_code}\n' -X POST "http://$PROMOTION_SVC:8080/api/v1/promotions/coupons/claim" -H "$AUTH" -H 'Content-Type: application/json' -d '{"code":"WELCOME50"}'

step "promotion calculation (with the coupon)"
curl -s -X POST "http://$PROMOTION_SVC:8080/api/v1/promotions/calculate" -H "$AUTH" -H 'Content-Type: application/json' \
  -d '{"items":[{"skuId":"33333333-3333-4333-8333-333333333301","categoryId":"11111111-1111-4111-8111-111111111101","quantity":1,"unitPriceCents":499900}],"couponCode":"WELCOME50"}'

step "admin: create a product"
SKU_CODE="SMOKE-$(date +%s)"
CREATE=$(curl -s -w '\n%{http_code}' -X POST "http://$PRODUCT_SVC:8080/api/v1/admin/products" -H "$AUTH" -H 'Content-Type: application/json' \
  -d "{\"title\":\"Smoke product\",\"categoryId\":\"11111111-1111-4111-8111-111111111101\",\"skus\":[{\"skuCode\":\"$SKU_CODE\",\"specs\":{\"color\":\"blue\"}}]}")
show "$CREATE" 400
NEW_PRODUCT=$(printf '%s' "$CREATE" | head -1 | python3 -c "import sys,json;print(json.load(sys.stdin)['productId'])" 2>/dev/null || echo "")
NEW_SKU=$(printf '%s' "$CREATE" | head -1 | python3 -c "import sys,json;print(json.load(sys.stdin)['skus'][0]['skuId'])" 2>/dev/null || echo "")

step "admin: update the product and activate it"
curl -s -o /dev/null -w 'update HTTP %{http_code}\n' -X PUT "http://$PRODUCT_SVC:8080/api/v1/admin/products/$NEW_PRODUCT" -H "$AUTH" -H 'Content-Type: application/json' \
  -d '{"title":"Smoke product v2","subtitle":"updated by the smoke test","categoryId":"11111111-1111-4111-8111-111111111101"}'
curl -s -o /dev/null -w 'activate HTTP %{http_code}\n' -X PATCH "http://$PRODUCT_SVC:8080/api/v1/admin/products/$NEW_PRODUCT/status" -H "$AUTH" -H 'Content-Type: application/json' -d '{"status":"ACTIVE"}'

step "admin: set a price for the new SKU"
curl -s -w '\nHTTP %{http_code}\n' -X PUT "http://$PRICING_SVC:8080/api/v1/admin/prices/skus/$NEW_SKU" -H "$AUTH" -H 'Content-Type: application/json' -d '{"priceCents":19900,"currency":"CNY"}'

step "admin: price history of the new SKU"
curl -s -H "$AUTH" "http://$PRICING_SVC:8080/api/v1/admin/prices/skus/$NEW_SKU/history" | head -c 400

step "cleanup: the smoke product back to DRAFT and deleted"
curl -s -o /dev/null -w 'status HTTP %{http_code}\n' -X PATCH "http://$PRODUCT_SVC:8080/api/v1/admin/products/$NEW_PRODUCT/status" -H "$AUTH" -H 'Content-Type: application/json' -d '{"status":"DRAFT"}'
curl -s -o /dev/null -w 'delete HTTP %{http_code}\n' -X DELETE "http://$PRODUCT_SVC:8080/api/v1/admin/products/$NEW_PRODUCT" -H "$AUTH"

printf '\nsmoke test finished\n'
