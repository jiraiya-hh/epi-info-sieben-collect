#!/bin/sh
# Make the app to give out from Gradle's release build:
#   KEY=path/to/release.keystore sieben/sign.sh OUT.apk
# The key's password is in a file beside it, KEY.password. Never put either here.
# It needs ANDROID_HOME, java and zip.
set -eu
here=$(cd "$(dirname "$0")/.." && pwd)
tools=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cp "$here"/collect_app/build/outputs/apk/release/ODK-Collect-release-unsigned.apk "$work/app.apk"
# Our Rust part is built for ARM. Without these, a device of another kind runs the ARM parts
# or refuses the app, and does not start it to fail.
zip -q -d "$work/app.apk" 'lib/x86/*' 'lib/x86_64/*' 'lib/armeabi/*'
for kind in arm64-v8a armeabi-v7a; do
	unzip -l "$work/app.apk" | grep -q "lib/$kind/libsieben_link.so" || {
		echo "The Rust part is missing for $kind: run sieben/core.sh, then build again."
		exit 1
	}
done
"$tools/zipalign" -P 16 4 "$work/app.apk" "$work/aligned.apk"
"$tools/apksigner" sign --ks "$KEY" --ks-pass "file:$KEY.password" --out "$1" "$work/aligned.apk"
rm -f "$1.idsig"
"$tools/apksigner" verify "$1"
sha256sum "$1"
