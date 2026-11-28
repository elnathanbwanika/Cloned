#!/usr/bin/env sh
# Quick local sanity check for a downloaded APK. Works with plain `sh`.
# Usage: sh scripts/check-release-apk.sh /path/to/LinkStreamz-latest.apk
set -eu

APK="${1:-}"
if [ -z "$APK" ]; then
  echo "Usage: sh scripts/check-release-apk.sh <apk-file>" >&2
  exit 2
fi
if [ ! -f "$APK" ]; then
  echo "NOT OK: file not found: $APK" >&2
  exit 2
fi

# A real APK is a ZIP containing AndroidManifest.xml. This catches renamed
# Actions artifact ZIPs, HTML 404 pages and truncated downloads.
if command -v unzip >/dev/null 2>&1; then
  if ! unzip -t "$APK" >/dev/null 2>&1; then
    echo "NOT OK: not a valid ZIP archive: $APK" >&2
    echo "You probably downloaded the Actions artifact ZIP or an HTML 404 page." >&2
    exit 1
  fi
  if ! unzip -l "$APK" 2>/dev/null | grep -q 'AndroidManifest.xml'; then
    echo "NOT OK: APK has no AndroidManifest.xml: $APK" >&2
    exit 1
  fi
  echo "OK: valid ZIP archive with AndroidManifest.xml"
else
  echo "NOTE: unzip not installed; ZIP structure was not checked" >&2
fi

# apksigner is the authoritative signature check when the Android SDK is present.
if command -v apksigner >/dev/null 2>&1; then
  if apksigner verify --verbose "$APK" >/dev/null 2>&1; then
    echo "OK: apksigner verify passed"
  else
    echo "NOT OK: apksigner verify failed (unsigned or invalid signature): $APK" >&2
    exit 1
  fi
else
  echo "NOTE: apksigner not installed; signature not checked locally" >&2
fi

ls -lh "$APK"
if command -v sha256sum >/dev/null 2>&1; then
  sha256sum "$APK"
fi
