#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GRADLE="$ROOT_DIR/tools/gradle/gradle-9.5.0/bin/gradle"

if [[ ! -x "$GRADLE" ]]; then
  "$ROOT_DIR/scripts/download_runtime_assets.sh"
fi

exec "$GRADLE" --no-daemon -p "$ROOT_DIR" -PautoaimExitAfterAutocapture=true runClient "$@"
