#!/bin/sh
# Checks that an APK ships the core library for every ABI and that each copy is
# 16 KB aligned (required by Google Play for apps targeting Android 15+).
# A missing ABI crashes the keyboard on those phones instead of failing the build.
set -eu

apk="$1"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
status=0
for abi in arm64-v8a armeabi-v7a x86_64; do
  so="lib/$abi/libngosen_android.so"
  if ! unzip -q -o "$apk" "$so" -d "$tmp" 2>/dev/null; then
    echo "missing: $so"
    status=1
    continue
  fi
  # Every LOAD segment's alignment (last column) must be 0x4000 or larger. A readelf that fails
  # or finds no segment must not pass as aligned.
  if ! segs=$(readelf -lW "$tmp/$so"); then
    echo "readelf failed: $so"
    status=1
    continue
  fi
  aligns=$(printf '%s\n' "$segs" | awk '$1 == "LOAD" { print $NF }')
  if [ -z "$aligns" ]; then
    echo "no LOAD segment: $so"
    status=1
    continue
  fi
  bad=""
  for align in $aligns; do
    [ $((align)) -lt 16384 ] && bad="$bad $align"
  done
  if [ -n "$bad" ]; then
    echo "not 16 KB aligned: $so ($bad)"
    status=1
  else
    echo "ok: $so"
  fi
done
exit $status
