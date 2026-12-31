#!/usr/bin/env bash
# sign.sh <unsigned.apk> <signed.apk>
# Signs a release with DEM's key. The key comes from the secret SIGNING_KEY (its password on the first line, then the key
# in base64) and is gone again when this ends. key-change.lineage is public: it is the old key's word that this one follows it,
# so Android takes the update over a version signed with the old key, and never the other way round.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
want=${CERT:-d023c18b3ae66d977d166cec4adcea53222b45e43cfae71c69eeb4d80995ffaa}
lineage=${LINEAGE:-$here/key-change.lineage}
if [ -z "${SIGNING_KEY:-}" ]; then echo "::error::The secret SIGNING_KEY is missing, so nothing is released. See the README, Signing."; exit 1; fi
umask 077
d=$(mktemp -d); trap 'rm -rf "$d"' EXIT
export KEYPASS; KEYPASS=$(printf '%s\n' "$SIGNING_KEY" | tr -d '\r' | sed -n 1p | tr -d '[:space:]')
echo "::add-mask::$KEYPASS"
printf '%s\n' "$SIGNING_KEY" | tr -d '\r' | sed 1d | tr -d '[:space:]' | base64 -d > "$d/key.p12"
unset SIGNING_KEY
tools=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)
"$tools/zipalign" -f -p 4 "$1" "$d/a.apk"
"$tools/apksigner" sign --ks "$d/key.p12" --ks-type PKCS12 --ks-key-alias dem --ks-pass env:KEYPASS --lineage "$lineage" \
  --min-sdk-version 29 --rotation-min-sdk-version 28 --v1-signing-enabled false --v2-signing-enabled false --v3-signing-enabled true --v4-signing-enabled false \
  --out "$2" "$d/a.apk"
got=$("$tools/apksigner" verify --min-sdk-version 29 --print-certs "$2" | grep -m1 'certificate SHA-256 digest' | sed 's/.*: //')
if [ "$got" != "$want" ]; then echo "::error::Signed with the wrong key ($got), so nothing is released."; rm -f "$2"; exit 1; fi
echo "Signed by $got"
