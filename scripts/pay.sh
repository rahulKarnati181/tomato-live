#!/usr/bin/env bash
# usage: bash scripts/pay.sh <order_id> <amount> [event_id]
source .env
T=$(date +%s)
BODY="{\"id\":\"${3:-evt_$T}\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"$1\",\"amount\":$2}}"
SIG=$(printf '%s.%s' "$T" "$BODY" | openssl dgst -sha256 -hmac "$WEBHOOK_SECRET" | sed 's/^.* //')
curl -s -X POST "${BASE_URL:-http://localhost:8080}/api/payments/webhook" \
  -H "Content-Type: application/json" -H "X-Signature: t=$T,v1=$SIG" -d "$BODY"