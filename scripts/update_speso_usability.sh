#!/bin/sh
# Usage: ./update_speso_usability.sh [assets_dir]   (run from anywhere; default assets dir ~/Downloads)
# Previews, applies, then shows git status. Commits only if you answer y. Never pushes.
set -e
REPO="${SPESO_REPO:-$HOME/git/speso}"
ASSETS="${1:-$HOME/Downloads}"
HERE="$(cd "$(dirname "$0")" && pwd)"
python3 "$HERE/update_speso_usability.py" --repo "$REPO" --assets "$ASSETS" --dry-run
printf "\nApply these changes? [y/N] "; read ans; [ "$ans" = y ] || { echo "aborted"; exit 0; }
python3 "$HERE/update_speso_usability.py" --repo "$REPO" --assets "$ASSETS"
cd "$REPO"; git status --short
printf "\nCommit? [y/N] "; read c
if [ "$c" = y ]; then
  git add usability README.md speso-article.html
  git commit -m "Add usability test video, screenshots and findings to article and README"
  echo "committed. Push with: git push"
fi
