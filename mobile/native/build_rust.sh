#!/usr/bin/env bash
# Builds libharf_rust.a (tinyasr + tinylid) for the given Android ABIs.
# Usage: ./native/build_rust.sh <output_dir> <abi1> [abi2 ...]
set -Eeuo pipefail

if [ "$#" -lt 2 ]; then
  echo "usage: $0 <output_dir> <abi1> [abi2 ...]" >&2
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CRATE_DIR="$SCRIPT_DIR/harf-rust"
OUT_DIR="$1"
shift

# Resolve cargo and rustup whether invoked from an interactive shell or Gradle.
for candidate in \
  "$HOME/.cargo/bin" \
  "$HOME/.local/share/mise/shims"; do
  if [ -d "$candidate" ] && [[ ":$PATH:" != *":$candidate:"* ]]; then
    export PATH="$candidate:$PATH"
  fi
done

if ! command -v cargo >/dev/null 2>&1; then
  echo "error: cargo not found on PATH (install Rust with Android targets)" >&2
  exit 1
fi

rust_target_of() {
  case "$1" in
    arm64-v8a) echo aarch64-linux-android ;;
    armeabi-v7a) echo armv7-linux-androideabi ;;
    x86_64) echo x86_64-linux-android ;;
    x86) echo i686-linux-android ;;
    *) echo "error: unsupported ABI: $1" >&2; return 1 ;;
  esac
}

# Select a rustup toolchain that has the requested Android targets installed, overriding the
# desktop repo's root rust-toolchain.toml when that pinned toolchain lacks Android targets.
pick_toolchain() {
  local target="$1"
  if [ -n "${HARF_ANDROID_RUST_TOOLCHAIN:-}" ]; then
    echo "$HARF_ANDROID_RUST_TOOLCHAIN"
    return 0
  fi
  if command -v rustup >/dev/null 2>&1; then
    if rustup target list --installed 2>/dev/null | grep -qx "$target"; then
      echo ""
      return 0
    fi
    for tc in stable $(rustup toolchain list 2>/dev/null | awk '{print $1}'); do
      if rustup target list --toolchain "$tc" --installed 2>/dev/null | grep -qx "$target"; then
        echo "$tc"
        return 0
      fi
    done
  fi
  echo ""
}

TARGET_DIR="${CARGO_TARGET_DIR:-$OUT_DIR/cargo-target}"
mkdir -p "$TARGET_DIR"

export CARGO_INCREMENTAL=0
export SOURCE_DATE_EPOCH=1
export TZ=UTC
export LC_ALL=C

for abi in "$@"; do
  target="$(rust_target_of "$abi")"
  toolchain="$(pick_toolchain "$target")"
  echo "Building libharf_rust.a for $abi ($target${toolchain:+, toolchain $toolchain})..."
  unset RUSTFLAGS
  CARGO_ENCODED_RUSTFLAGS="-Cdebuginfo=0"
  if [ "$abi" = "armeabi-v7a" ]; then
    CARGO_ENCODED_RUSTFLAGS="${CARGO_ENCODED_RUSTFLAGS}$(printf '\037')-Ctarget-feature=+neon"
  fi
  export CARGO_ENCODED_RUSTFLAGS
  (
    cd "$CRATE_DIR"
    if [ -n "$toolchain" ]; then
      RUSTUP_TOOLCHAIN="$toolchain" cargo build --release --offline --target "$target" --target-dir "$TARGET_DIR"
    else
      cargo build --release --offline --target "$target" --target-dir "$TARGET_DIR"
    fi
  )
  mkdir -p "$OUT_DIR/$abi"
  cp -f "$TARGET_DIR/$target/release/libharf_rust.a" "$OUT_DIR/$abi/libharf_rust.a"
done
