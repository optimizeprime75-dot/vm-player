#!/usr/bin/env bash
# Fetch jaudiotagger (audio tag editing) jar from Maven Central and verify SHA-1.
# Pinned version for reproducible rebuilds.
set -euo pipefail
cd "$(dirname "$0")"
V="3.0.1"
BASE="https://repo1.maven.org/maven2/net/jthink/jaudiotagger/$V"
if [ ! -f "jaudiotagger-$V.jar" ]; then
  curl -fLO "$BASE/jaudiotagger-$V.jar"
fi
curl -fsSL "$BASE/jaudiotagger-$V.jar.sha1" -o "jaudiotagger-$V.jar.sha1"
EXPECTED="$(cat "jaudiotagger-$V.jar.sha1")"
ACTUAL="$(sha1sum "jaudiotagger-$V.jar" | awk '{print $1}')"
if [ "$EXPECTED" != "$ACTUAL" ]; then
  echo "SHA-1 MISMATCH: expected $EXPECTED got $ACTUAL" >&2
  exit 1
fi
echo "jaudiotagger-$V.jar OK (sha1 $ACTUAL)"
ls -lh "jaudiotagger-$V.jar"
