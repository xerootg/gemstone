#!/usr/bin/env bash
# Build the shared Rust audiodev UniFFI native libraries and Kotlin bindings for Gemstone.
#
# Uses a sibling ../btaudioctl checkout when present (or AUDIODEV_DIR), otherwise fetches
# xerootg/btaudioctl at AUDIODEV_REF (commit SHA, tag, or branch) into build/audiodev-src.
set -euo pipefail

GEM_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
AUDIODEV_REPO="${AUDIODEV_REPO:-https://github.com/xerootg/btaudioctl.git}"
AUDIODEV_REF="${AUDIODEV_REF:-a000f7c62cc7195594e91bed33e1aed0927b63b7}"

if [[ -n "${AUDIODEV_DIR:-}" && -d "$AUDIODEV_DIR/crates/audiodev-uniffi" ]]; then
  SRC="$AUDIODEV_DIR"
elif [[ -d "$GEM_ROOT/../btaudioctl/crates/audiodev-uniffi" ]]; then
  SRC="$(cd "$GEM_ROOT/../btaudioctl" && pwd)"
else
  SRC="$GEM_ROOT/build/audiodev-src"
  if [[ ! -d "$SRC/.git" ]]; then
    mkdir -p "$SRC"
    git -C "$SRC" init -q
    git -C "$SRC" remote add origin "$AUDIODEV_REPO"
  fi
  current_head="$(git -C "$SRC" rev-parse --verify HEAD 2>/dev/null || true)"
  if [[ "$current_head" != "$AUDIODEV_REF" ]]; then
    git -C "$SRC" fetch --depth 1 origin "$AUDIODEV_REF"
    git -C "$SRC" checkout --detach FETCH_HEAD
  fi
fi

exec "$SRC/scripts/build-android-uniffi.sh" \
  "$GEM_ROOT/app/src/main/kotlin" \
  "$GEM_ROOT/app/src/main/jniLibs" \
  "$GEM_ROOT/app/audiodev-host-jni"
