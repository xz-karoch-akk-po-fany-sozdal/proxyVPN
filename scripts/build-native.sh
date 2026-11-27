#!/usr/bin/env bash
# Готовит нативные компоненты и кладёт их в app/src/main/jniLibs/<abi>/:
#   libsingbox.so              — официальный бинарник sing-box для Android (скачивается из GitHub Releases)
#   libhev-socks5-tunnel.so    — tun2socks (hev-socks5-tunnel), собирается через ndk-build
#
# Переменные окружения:
#   ABIS             arm64-v8a (по умолчанию) | "arm64-v8a,armeabi-v7a" | x86_64 (для эмулятора)
#   SINGBOX_VERSION  версия sing-box без "v" (по умолчанию 1.12.12)
#   HEV_REF          тег/коммит hev-socks5-tunnel (по умолчанию — ветка по умолчанию)
#   ANDROID_NDK_ROOT или ANDROID_NDK_HOME — путь к NDK
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ABIS="${ABIS:-arm64-v8a}"
SINGBOX_VERSION="${SINGBOX_VERSION:-1.12.12}"
HEV_REF="${HEV_REF:-}"
NDK="${ANDROID_NDK_ROOT:-${ANDROID_NDK_HOME:-}}"
OUT="$ROOT/app/src/main/jniLibs"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

if [ -z "$NDK" ] || [ ! -x "$NDK/ndk-build" ]; then
  echo "::error::Android NDK не найден (ANDROID_NDK_ROOT=$NDK)"; exit 1
fi

IFS=',' read -r -a ABI_LIST <<< "$ABIS"

echo "== sing-box v$SINGBOX_VERSION =="
for abi in "${ABI_LIST[@]}"; do
  case "$abi" in
    arm64-v8a)   a=arm64 ;;
    armeabi-v7a) a=arm ;;
    x86_64)      a=amd64 ;;
    *) echo "::error::Неподдерживаемый ABI: $abi"; exit 1 ;;
  esac
  url="https://github.com/SagerNet/sing-box/releases/download/v${SINGBOX_VERSION}/sing-box-${SINGBOX_VERSION}-android-${a}.tar.gz"
  echo "download $url"
  curl -fL --retry 3 --retry-delay 3 -o "$WORK/sb-$a.tgz" "$url"
  mkdir -p "$WORK/sb-$a"
  tar -xzf "$WORK/sb-$a.tgz" -C "$WORK/sb-$a"
  bin="$(find "$WORK/sb-$a" -type f -name sing-box | head -n1)"
  [ -n "$bin" ] || { echo "::error::в архиве нет файла sing-box"; exit 1; }
  mkdir -p "$OUT/$abi"
  install -m 0755 "$bin" "$OUT/$abi/libsingbox.so"
  ls -l "$OUT/$abi/libsingbox.so"
done

echo "== hev-socks5-tunnel =="
mkdir -p "$WORK/hev"
if [ -n "$HEV_REF" ]; then
  git clone https://github.com/heiher/hev-socks5-tunnel "$WORK/hev/jni"
  git -C "$WORK/hev/jni" checkout "$HEV_REF"
  git -C "$WORK/hev/jni" submodule update --init --recursive
else
  git clone --recursive --depth 1 https://github.com/heiher/hev-socks5-tunnel "$WORK/hev/jni"
fi
( cd "$WORK/hev" && "$NDK/ndk-build" APP_ABI="${ABIS//,/ }" APP_PLATFORM=android-26 -j"$(nproc)" )
for abi in "${ABI_LIST[@]}"; do
  so="$WORK/hev/libs/$abi/libhev-socks5-tunnel.so"
  [ -f "$so" ] || { echo "::error::не собралась $so"; exit 1; }
  mkdir -p "$OUT/$abi"
  install -m 0644 "$so" "$OUT/$abi/libhev-socks5-tunnel.so"
  ls -l "$OUT/$abi/libhev-socks5-tunnel.so"
done
echo "OK"
