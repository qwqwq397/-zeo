#!/bin/bash
# Internal testing only. Keep the private signing directory outside the repository.
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export PATH="$JAVA_HOME/bin:$PATH"
tools="${ANDROID_HOME:-$HOME/Library/Android/sdk}/build-tools/36.0.0"
store="${MEIJIAN_SIGN_DIR:-$PWD/../.meijian-signing}"
unsigned=android/app/build/outputs/apk/beta/app-beta-unsigned.apk
file=梅间-1.1.0-beta.1.apk
if [[ "${1:-}" = "--init" ]]; then
    mkdir -m 700 "$store"
    openssl rand -hex 32 > "$store/beta-pass"
    keytool -genkeypair -alias meijian-beta -keyalg RSA -keysize 3072 -validity 10000 \
        -storetype PKCS12 -keystore "$store/beta.p12" -storepass:file "$store/beta-pass" \
        -dname "CN=Meijian Internal Testing"
fi
test -f "$store/beta.p12" && test -f "$store/beta-pass" || { echo "缺少内测签名文件，请恢复原文件"; exit 1; }
"$tools/aapt" dump badging "$unsigned" | grep "^package: name='com.example.iloveyou.meijian.beta' versionCode='11' versionName='1.1.0-beta.1'"
"$tools/zipalign" -c -P 16 4 "$unsigned"
mkdir -p 交付
"$tools/apksigner" sign --ks "$store/beta.p12" --ks-key-alias meijian-beta \
    --ks-pass "file:$store/beta-pass" --v4-signing-enabled false \
    --out "交付/$file.new" "$unsigned"
cd 交付
"$tools/apksigner" verify --verbose --print-certs "$file.new"
mv -f "$file.new" "$file"
shasum -a 256 "$file" > "$file.sha256"
shasum -a 256 -c "$file.sha256"
