#!/usr/bin/env bash
# Google's text reader (the camera, android-v64) makes its parts by name with their empty constructor. The shrinker once
# took those constructors out, which no test sees: the camera would only ever have been broken in the released app.
#   tools/android-parts.sh [app-release.apk]
# Fails when the built APK is missing one. Needs build-tools' dexdump.
set -euo pipefail
cd "$(dirname "$0")/.."
apk="${1:-android/app/build/outputs/apk/release/app-release.apk}"
[ -f "$apk" ] || { echo "No APK at $apk"; exit 1; }
sdk="${ANDROID_HOME:-$HOME/.pn-android/sdk}"
dump=$( (ls -d "$sdk"/build-tools/*/dexdump 2>/dev/null || true) | sort -V | tail -n 1)
[ -x "$dump" ] || { echo "No dexdump in $sdk/build-tools"; exit 1; }
d=$(mktemp -d); trap 'rm -rf "$d"' EXIT
"$dump" "$apk" > "$d/dex.txt"
bad=0
for c in com/google/mlkit/common/internal/CommonComponentRegistrar com/google/mlkit/vision/common/internal/VisionCommonRegistrar com/google/mlkit/vision/text/internal/TextRegistrar; do
  # the class's own block: from its descriptor to the next class
  if awk -v c="L$c;" '/Class descriptor/ { on = index($0, c) > 0 } on && /name +: .<init>/ { ok = 1 } END { exit !ok }' "$d/dex.txt"; then
    echo "kept: $c"
  else
    echo "MISSING its constructor: $c (android/app/proguard-rules.pro keeps it; the camera can't read without it)"; bad=1
  fi
done
exit $bad
