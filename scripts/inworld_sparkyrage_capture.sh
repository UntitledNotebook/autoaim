#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GRADLE="$ROOT_DIR/tools/gradle/gradle-9.5.0/bin/gradle"
WORLD_ID="${1:-autoaim_flat}"
if [[ $# -gt 0 ]]; then
  shift
fi
SCENARIO="${AUTOAIM_SCENARIO:-sparkyrage_mixed_random}"
TARGET_NAME="${AUTOAIM_TARGET_NAME:-sparkyrage}"
CAPTURE_COUNT="${AUTOAIM_CAPTURE_COUNT:-1}"
READY_TICKS="${AUTOAIM_SCENARIO_READY_TICKS:-80}"
CAPTURE_DELAY_TICKS="${AUTOAIM_SCENARIO_CAPTURE_DELAY_TICKS:-220}"
DEPTH_MIN="${AUTOAIM_TARGET_DEPTH_MIN:-}"
DEPTH_MAX="${AUTOAIM_TARGET_DEPTH_MAX:-}"
CAMERA_MODE="${AUTOAIM_CAMERA_MODE:-}"
TARGET_MOTION="${AUTOAIM_TARGET_MOTION:-}"
TARGET_YAW_MODE="${AUTOAIM_TARGET_YAW_MODE:-}"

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

GRADLE_PROPS=(
  -PautoaimAutocapture=false
  "-PautoaimScenario=$SCENARIO"
  "-PautoaimTargetName=$TARGET_NAME"
  "-PautoaimScenarioCaptures=$CAPTURE_COUNT"
  "-PautoaimScenarioTargetReadyTicks=$READY_TICKS"
  "-PautoaimScenarioCaptureDelayTicks=$CAPTURE_DELAY_TICKS"
  "-PautoaimQuickPlayWorld=$WORLD_ID"
  -PautoaimLockScenePlayer=true
  -PautoaimExitAfterScenarioCapture=true
)
if [[ -n "$DEPTH_MIN" ]]; then
  GRADLE_PROPS+=("-PautoaimScenarioDepthMin=$DEPTH_MIN")
fi
if [[ -n "$DEPTH_MAX" ]]; then
  GRADLE_PROPS+=("-PautoaimScenarioDepthMax=$DEPTH_MAX")
fi
if [[ -n "$CAMERA_MODE" ]]; then
  GRADLE_PROPS+=("-PautoaimScenarioCameraMode=$CAMERA_MODE")
fi
if [[ -n "$TARGET_MOTION" ]]; then
  GRADLE_PROPS+=("-PautoaimScenarioTargetMotion=$TARGET_MOTION")
fi
if [[ -n "$TARGET_YAW_MODE" ]]; then
  GRADLE_PROPS+=("-PautoaimScenarioTargetYawMode=$TARGET_YAW_MODE")
fi

exec "$GRADLE" --no-daemon -p "$ROOT_DIR" "${GRADLE_PROPS[@]}" runClient "$@"
