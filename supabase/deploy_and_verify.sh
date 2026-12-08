#!/usr/bin/env bash
set -euo pipefail

PROJECT_REF="${SUPABASE_PROJECT_REF:-srbciqrrarvxrtjuyezd}"
SUPABASE_URL="https://${PROJECT_REF}.supabase.co"
CLI="${SUPABASE_CLI:-npx --yes supabase@latest}"

echo "=== Meet Social Media: Supabase Push Provider Deploy & Verify ==="

if [[ ! -f "supabase/functions/_shared/firebaseAuth.ts" ]]; then
  echo "ERROR: Run this script from the repository root containing supabase/functions/_shared/firebaseAuth.ts."
  exit 1
fi

if [[ -z "${SUPABASE_ACCESS_TOKEN:-}" ]] && [[ ! -f "${HOME}/.supabase/access-token" ]]; then
  echo "ERROR: SUPABASE_ACCESS_TOKEN is not visible in this shell environment."
  echo "Run this script from your terminal (with SUPABASE_ACCESS_TOKEN exported, without pasting tokens into chat or code):"
  echo "  export SUPABASE_ACCESS_TOKEN=\"<your-supabase-pat>\""
  echo "  export ONESIGNAL_REST_API_KEY=\"<your-onesignal-rest-api-key>\""
  echo "  export FIREBASE_SERVICE_ACCOUNT_JSON=\"\$(cat path/to/service-account.json)\""
  echo "  bash supabase/deploy_and_verify.sh"
  exit 1
fi

if [[ -n "${SUPABASE_ACCESS_TOKEN:-}" ]]; then
  echo "--- Step 1: Verifying Supabase project access ---"
  HTTP_CODE=$(curl -sS -o /dev/null -w "%{http_code}" \
    -H "Authorization: Bearer ${SUPABASE_ACCESS_TOKEN}" \
    "https://api.supabase.com/v1/projects/${PROJECT_REF}")
  if [[ "${HTTP_CODE}" != "200" ]]; then
    echo "ERROR: Unable to access Supabase project ${PROJECT_REF} (Management API HTTP ${HTTP_CODE})."
    exit 1
  fi
  echo "Project ${PROJECT_REF} access verified (HTTP 200)."
fi

echo "--- Step 2: Linking project and applying database migration ---"
$CLI link --project-ref "${PROJECT_REF}"
if [[ -n "${SUPABASE_DB_PASSWORD:-}" ]]; then
  $CLI db push --remote="${PROJECT_REF}" --password="${SUPABASE_DB_PASSWORD}"
else
  $CLI db push --remote="${PROJECT_REF}"
fi

echo "--- Step 3: Configuring Edge Function secrets ---"
SECRET_ARGS=()
if [[ -n "${ONESIGNAL_REST_API_KEY:-}" ]]; then
  SECRET_ARGS+=("ONESIGNAL_REST_API_KEY=${ONESIGNAL_REST_API_KEY}")
else
  echo "WARN: ONESIGNAL_REST_API_KEY is unset in env; leaving existing Supabase secret unchanged if already set."
fi
if [[ -n "${FIREBASE_SERVICE_ACCOUNT_JSON:-}" ]]; then
  SECRET_ARGS+=("FIREBASE_SERVICE_ACCOUNT_JSON=${FIREBASE_SERVICE_ACCOUNT_JSON}")
else
  echo "WARN: FIREBASE_SERVICE_ACCOUNT_JSON is unset in env; FCM HTTP v1 test push requires this secret."
fi
if [[ ${#SECRET_ARGS[@]} -gt 0 ]]; then
  $CLI secrets set --remote="${PROJECT_REF}" "${SECRET_ARGS[@]}"
fi

echo "--- Step 4: Deploying Edge Functions (bundling _shared/firebaseAuth.ts via --use-api) ---"
$CLI functions deploy push-provider-config --remote="${PROJECT_REF}" --no-verify-jwt --use-api
$CLI functions deploy send-test-push --remote="${PROJECT_REF}" --no-verify-jwt --use-api
$CLI functions deploy stars-wallet-api --remote="${PROJECT_REF}" --no-verify-jwt --use-api
$CLI functions deploy reels-interact --remote="${PROJECT_REF}" --no-verify-jwt --use-api

echo "--- Step 5: Verifying live Edge Function endpoints ---"
CONFIG_CODE=$(curl -sS -o /tmp/push_cfg_probe.json -w "%{http_code}" "${SUPABASE_URL}/functions/v1/push-provider-config")
TEST_CODE=$(curl -sS -o /tmp/push_test_probe.json -w "%{http_code}" -X POST "${SUPABASE_URL}/functions/v1/send-test-push")
WALLET_CODE=$(curl -sS -o /tmp/stars_wallet_probe.json -w "%{http_code}" "${SUPABASE_URL}/functions/v1/stars-wallet-api")
REELS_CODE=$(curl -sS -o /tmp/reels_interact_probe.json -w "%{http_code}" -X POST "${SUPABASE_URL}/functions/v1/reels-interact")

echo "push-provider-config unauthenticated probe HTTP status: ${CONFIG_CODE} (expected 401)"
cat /tmp/push_cfg_probe.json; echo ""
echo "send-test-push unauthenticated probe HTTP status: ${TEST_CODE} (expected 401)"
cat /tmp/push_test_probe.json; echo ""
echo "stars-wallet-api unauthenticated probe HTTP status: ${WALLET_CODE} (expected 401)"
cat /tmp/stars_wallet_probe.json; echo ""
echo "reels-interact unauthenticated probe HTTP status: ${REELS_CODE} (expected 401)"
cat /tmp/reels_interact_probe.json; echo ""

if [[ "${CONFIG_CODE}" == "404" ]] || [[ "${TEST_CODE}" == "404" ]] || [[ "${WALLET_CODE}" == "404" ]] || [[ "${REELS_CODE}" == "404" ]]; then
  echo "ERROR: One or more Edge Functions returned 404 Not Found after deploy."
  exit 1
fi

if [[ -n "${FIREBASE_ADMIN_ID_TOKEN:-}" ]]; then
  echo "--- Step 6: Verifying authenticated admin GET /functions/v1/push-provider-config ---"
  curl -sfS \
    -H "x-firebase-auth: Bearer ${FIREBASE_ADMIN_ID_TOKEN}" \
    -H "apikey: ${SUPABASE_ANON_KEY:-}" \
    "${SUPABASE_URL}/functions/v1/push-provider-config"
  echo ""
fi

echo "Deployment and verification completed cleanly."
