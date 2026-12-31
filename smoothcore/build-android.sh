#!/usr/bin/env sh
# Kompilasi engine Rust untuk Android. Butuh rustup + Android NDK.
# ABIS="arm64-v8a armeabi-v7a x86_64" untuk memilih arsitektur.
set -eu
cd "$(dirname "$0")"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:?set ANDROID_NDK_HOME ke folder NDK}}"
BIN="$NDK/toolchains/llvm/prebuilt/${NDK_HOST:-linux-x86_64}/bin"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$BIN/aarch64-linux-android23-clang"
export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER="$BIN/armv7a-linux-androideabi23-clang"
export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$BIN/x86_64-linux-android23-clang"
for abi in ${ABIS:-arm64-v8a armeabi-v7a}; do
    case "$abi" in
        arm64-v8a) target=aarch64-linux-android ;;
        armeabi-v7a) target=armv7-linux-androideabi ;;
        x86_64) target=x86_64-linux-android ;;
        *) echo "ABI tidak dikenal: $abi" >&2; exit 1 ;;
    esac
    rustup target add "$target"
    cargo build --release --lib --target "$target"
    mkdir -p "../app/src/main/jniLibs/$abi"
    cp "target/$target/release/libsmoothcore.so" "../app/src/main/jniLibs/$abi/"
done
