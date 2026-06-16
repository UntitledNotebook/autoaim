#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GRADLE="$ROOT_DIR/tools/gradle/gradle-9.5.0/bin/gradle"
WORLD_ID="${1:-autoaim_flat}"
SCENARIO="${AUTOAIM_SCENARIO:-sparkyrage_ground_random}"
TARGET_NAME="${AUTOAIM_TARGET_NAME:-sparkyrage}"

if [[ ! -x "$GRADLE" ]]; then
  "$ROOT_DIR/scripts/download_runtime_assets.sh"
fi

"$ROOT_DIR/scripts/create_superflat_world.sh" "$WORLD_ID" >/dev/null

OPTIONS_FILE="$ROOT_DIR/run/client/options.txt"
mkdir -p "$(dirname "$OPTIONS_FILE")"
touch "$OPTIONS_FILE"
if grep -q '^tutorialStep:' "$OPTIONS_FILE"; then
  OPTIONS_TMP="$(mktemp "$ROOT_DIR/run/client/options.txt.XXXXXX")"
  sed 's/^tutorialStep:.*/tutorialStep:none/' "$OPTIONS_FILE" > "$OPTIONS_TMP"
  mv "$OPTIONS_TMP" "$OPTIONS_FILE"
else
  printf '\ntutorialStep:none\n' >> "$OPTIONS_FILE"
fi

exec "$GRADLE" --no-daemon -p "$ROOT_DIR" \
  -PautoaimAutocapture=false \
  -PautoaimScenario="$SCENARIO" \
  -PautoaimTargetName="$TARGET_NAME" \
  -PautoaimQuickPlayWorld="$WORLD_ID" \
  -PautoaimExitAfterScenarioCapture=true \
  runClient "$@"
