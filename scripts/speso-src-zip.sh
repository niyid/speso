#!/usr/bin/env bash
# Capture only the source code of https://github.com/niyid/speso as a zip file.
#
# Usage:
#   ./speso-src-zip.sh [options]
#
# Options:
#   -o FILE      output zip name          (default: speso-src.zip)
#   -r URL       repository to clone      (default: https://github.com/niyid/speso.git)
#   -b BRANCH    branch or tag            (default: main)
#   --no-tests   leave out src/test
#   --with-build also include build.sh, test.sh, build.gradle, settings.gradle
#
# By default the zip holds ONLY src/ (src/main/java/com/techducat/speso/*.java
# and src/test/...). Docs, HTML, images, the usability/ folder and
# build output (out/, *.class) are left out.
set -euo pipefail

REPO="https://github.com/niyid/speso.git"
BRANCH="main"
OUT="speso-src.zip"
TESTS=1
BUILD=0

while [ $# -gt 0 ]; do
  case "$1" in
    -o) OUT="$2"; shift 2 ;;
    -r) REPO="$2"; shift 2 ;;
    -b) BRANCH="$2"; shift 2 ;;
    --no-tests) TESTS=0; shift ;;
    --with-build) BUILD=1; shift ;;
    -h|--help) sed -n '2,17p' "$0"; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 1 ;;
  esac
done

for tool in git zip; do
  command -v "$tool" >/dev/null || { echo "error: '$tool' is required" >&2; exit 1; }
done

# Resolve the output path before we change directory
case "$OUT" in /*) ;; *) OUT="$PWD/$OUT" ;; esac

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

echo "Cloning $REPO ($BRANCH)..."
git clone --quiet --depth 1 --branch "$BRANCH" "$REPO" "$TMP/speso"
cd "$TMP/speso"

[ -d src ] || { echo "error: no src/ directory in repository" >&2; exit 1; }

# Paths to include
INCLUDE=(src/main)
[ "$TESTS" -eq 1 ] && [ -d src/test ] && INCLUDE+=(src/test)
if [ "$BUILD" -eq 1 ]; then
  for f in build.sh test.sh build.gradle settings.gradle; do
    [ -f "$f" ] && INCLUDE+=("$f")
  done
fi

rm -f "$OUT"
zip -q -r "$OUT" "${INCLUDE[@]}" \
  -x '*.class' '*.jar' '*.DS_Store' '*/out/*' '*/build/*'

COUNT=$(unzip -Z1 "$OUT" | grep -vc '/$' || true)
echo "Created $OUT ($COUNT files, $(du -h "$OUT" | cut -f1))"
unzip -Z1 "$OUT" | grep -v '/$' | sed 's/^/  /'
