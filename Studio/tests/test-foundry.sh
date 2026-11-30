#!/usr/bin/env bash
set -euo pipefail
studio="$(cd "$(dirname "$0")/.." && pwd)"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
src="$studio/android/src/com/xxxink/foundry"
set -- "$src/DraftStore.java" "$src/SiteMarkup.java" "$src/FoundryJobs.java" "$studio/tests/FoundryCoreTest.java"
if command -v javac >/dev/null; then
  javac --release 11 -d "$work" "$@"
else
  java -jar "$ARCHIVE_ECJ_JAR" -11 -d "$work" "$@"
fi
java -cp "$work" com.xxxink.foundry.FoundryCoreTest
node --check "$studio/android/assets/foundry/xray.js"
bash -n "$studio/android/assets/termux/workbench.sh"
