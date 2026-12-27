#!/bin/sh
# Build the Rust part (locked files, receipts) and put it into the app:
#   sieben/core.sh path/to/epiinfo-rs/phone-helper [virtual]
# "virtual" makes it for a virtual phone on this computer as well.
# It needs the tools named in phone-helper/android/build.sh.
set -eu
from=$(cd "$1" && pwd)
to=$(cd "$(dirname "$0")/.." && pwd)/collect_app/src/main/jniLibs
T=${ANDROID_OPEN_TOOLS:-$HOME/.local/share/android-open-tools}
export RUSTUP_HOME="$T/rustup" CARGO_HOME="$T/cargo" PATH="$T/cargo/bin:$PATH"
BIN=$(ls -d "$T"/ndk/*/toolchains/llvm/prebuilt/linux-x86_64/bin)
# 16 KB pages: newer Android devices refuse smaller ones. The name of the home folder stays out.
export RUSTFLAGS="-Clink-arg=-Wl,-zmax-page-size=16384 --remap-path-prefix=$HOME=home"
cd "$from"

# one kind of phone: Rust's name, clang's name, Android's folder
build() {
	small=$(echo "$1" | tr - _)
	big=$(echo "$small" | tr '[:lower:]' '[:upper:]')
	export "CC_$small=$BIN/$2-clang" "AR_$small=$BIN/llvm-ar" "CARGO_TARGET_${big}_LINKER=$BIN/$2-clang"
	cargo build --release --lib -j4 --features inside-collect --target-dir target/collect --target "$1"
	mkdir -p "$to/$3"
	cp "target/collect/$1/release/libsieben_link.so" "$to/$3/"
}

rm -rf "$to"
build aarch64-linux-android aarch64-linux-android26 arm64-v8a
build armv7-linux-androideabi armv7a-linux-androideabi26 armeabi-v7a
[ "${2:-}" != virtual ] || build x86_64-linux-android x86_64-linux-android26 x86_64
if grep -aqr "$HOME" "$to"; then echo "The program names the home folder."; exit 1; fi
ls -l "$to"/*
