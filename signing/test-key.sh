#!/usr/bin/env bash
# For the tests only: signs with a key made on the spot, which follows the old key the same way the real one does.
# The real key is never near a test. The old key is taken from the last version that still had it in the repo.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd); d=$(mktemp -d); trap 'rm -rf "$d"' EXIT
tools=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)
git fetch -q --depth 1 origin refs/tags/v2.2.21:refs/tags/v2.2.21 2>/dev/null || true
git show v2.2.21:app/hingehome.keystore > "$d/old"
keytool -genkeypair -keystore "$d/new.p12" -storetype PKCS12 -alias dem -keyalg RSA -keysize 2048 -validity 10 -dname CN=Test -storepass testtest 2>/dev/null
"$tools/apksigner" rotate --out "$d/lineage" --old-signer --ks "$d/old" --ks-key-alias hingehome --ks-pass pass:hingehome \
  --set-installed-data true --set-shared-uid false --set-permission false --set-rollback false --set-auth false \
  --new-signer --ks "$d/new.p12" --ks-key-alias dem --ks-pass pass:testtest
cert=$(keytool -exportcert -keystore "$d/new.p12" -alias dem -storepass testtest 2>/dev/null | sha256sum | cut -d' ' -f1)
o=app/build/outputs/apk/release
SIGNING_KEY="testtest
$(base64 -w0 "$d/new.p12")" CERT=$cert LINEAGE="$d/lineage" "$here/sign.sh" $o/app-release-unsigned.apk $o/app-release.apk
# a fake update: the same app, signed with the old key that anyone could copy
"$tools/zipalign" -f -p 4 $o/app-release-unsigned.apk $o/f.apk
"$tools/apksigner" sign --ks "$d/old" --ks-key-alias hingehome --ks-pass pass:hingehome --min-sdk-version 29 --out $o/fake.apk $o/f.apk
rm -f $o/f.apk
