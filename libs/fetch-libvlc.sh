#!/usr/bin/env bash
# Fetch libVLC (Power engine) AAR from Maven Central and verify SHA-1.
# Pinned version for reproducible rebuilds.
set -euo pipefail
cd "$(dirname "$0")"
V="3.7.8"
BASE="https://repo1.maven.org/maven2/org/videolan/android/libvlc-all/$V"
if [ ! -f "libvlc-all-$V.aar" ]; then
  curl -fLO "$BASE/libvlc-all-$V.aar"
fi
curl -fsSL "$BASE/libvlc-all-$V.aar.sha1" -o "libvlc-all-$V.aar.sha1"
EXPECTED="$(cat "libvlc-all-$V.aar.sha1")"
ACTUAL="$(sha1sum "libvlc-all-$V.aar" | awk '{print $1}')"
if [ "$EXPECTED" != "$ACTUAL" ]; then
  echo "SHA-1 MISMATCH: expected $EXPECTED got $ACTUAL" >&2
  exit 1
fi
echo "libvlc-all-$V.aar OK (sha1 $ACTUAL)"
ls -lh "libvlc-all-$V.aar"
