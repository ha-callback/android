#!/usr/bin/env bash
# Writes the real Firebase config for CI from the repository secret
# GOOGLE_SERVICES_JSON (base64 of app/google-services.json), passed in the
# environment. Without it (forks, pull requests from forks) the build uses the
# committed placeholder, with Firebase off; with --require that's an error
# (release builds can't ring without it). Spaces, line breaks and quotes
# picked up when pasting are ignored.
set -euo pipefail

require=false
[ "${1:-}" = "--require" ] && require=true

if [ -z "${GOOGLE_SERVICES_JSON:-}" ]; then
  if $require; then
    echo "::error::GOOGLE_SERVICES_JSON isn't set. A release without it can't receive calls. Set it with: base64 < app/google-services.json | gh secret set GOOGLE_SERVICES_JSON --repo ha-callback/android"
    exit 1
  fi
  echo "GOOGLE_SERVICES_JSON isn't set: building with the placeholder app/google-services.json (Firebase off)."
  exit 0
fi
encoded=$(printf '%s' "$GOOGLE_SERVICES_JSON" | tr -d '[:space:]"')
echo "GOOGLE_SERVICES_JSON: ${#encoded} characters"
if ! printf '%s' "$encoded" | base64 -d > app/google-services.json 2>/dev/null \
    || ! jq -e . app/google-services.json >/dev/null 2>&1; then
  echo "::error::GOOGLE_SERVICES_JSON isn't base64-encoded JSON. Set it again with: base64 < app/google-services.json | gh secret set GOOGLE_SERVICES_JSON --repo ha-callback/android"
  exit 1
fi
expected=com.sushant.ha_callback
if ! jq -e --arg p "$expected" \
    'any(.client[]?; .client_info.android_client_info.package_name == $p)' \
    app/google-services.json >/dev/null; then
  echo "::error::app/google-services.json from GOOGLE_SERVICES_JSON has no Android app with package_name $expected. Download the config for $expected from the Firebase console and set the secret again."
  exit 1
fi
if grep -q YOUR_API_KEY app/google-services.json; then
  echo "::error::GOOGLE_SERVICES_JSON holds the placeholder, not the real config."
  exit 1
fi
echo "app/google-services.json: written from GOOGLE_SERVICES_JSON (Firebase on, package $expected)"
