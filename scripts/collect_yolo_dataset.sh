#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORLD_ID="${AUTOAIM_WORLD_ID:-autoaim_flat}"
CAPTURE_COUNT="${AUTOAIM_CAPTURE_COUNT:-100}"
SCENARIO="${AUTOAIM_SCENARIO:-sparkyrage_mixed_random}"
READY_TICKS="${AUTOAIM_SCENARIO_READY_TICKS:-10}"
CAPTURE_DELAY_TICKS="${AUTOAIM_SCENARIO_CAPTURE_DELAY_TICKS:-5}"
OUTPUT_DIR="${AUTOAIM_YOLO_OUTPUT:-$ROOT_DIR/data/yolo/autoaim_player}"
DEPTH_MIN="${AUTOAIM_TARGET_DEPTH_MIN:-}"
DEPTH_MAX="${AUTOAIM_TARGET_DEPTH_MAX:-}"
CAMERA_MODE="${AUTOAIM_CAMERA_MODE:-}"
TARGET_MOTION="${AUTOAIM_TARGET_MOTION:-}"
TARGET_YAW_MODE="${AUTOAIM_TARGET_YAW_MODE:-}"

export AUTOAIM_CAPTURE_COUNT="$CAPTURE_COUNT"
export AUTOAIM_SCENARIO="$SCENARIO"
export AUTOAIM_SCENARIO_READY_TICKS="$READY_TICKS"
export AUTOAIM_SCENARIO_CAPTURE_DELAY_TICKS="$CAPTURE_DELAY_TICKS"
if [[ -n "$DEPTH_MIN" ]]; then
  export AUTOAIM_TARGET_DEPTH_MIN="$DEPTH_MIN"
fi
if [[ -n "$DEPTH_MAX" ]]; then
  export AUTOAIM_TARGET_DEPTH_MAX="$DEPTH_MAX"
fi
if [[ -n "$CAMERA_MODE" ]]; then
  export AUTOAIM_CAMERA_MODE="$CAMERA_MODE"
fi
if [[ -n "$TARGET_MOTION" ]]; then
  export AUTOAIM_TARGET_MOTION="$TARGET_MOTION"
fi
if [[ -n "$TARGET_YAW_MODE" ]]; then
  export AUTOAIM_TARGET_YAW_MODE="$TARGET_YAW_MODE"
fi

echo "AutoAim capture config: count=$CAPTURE_COUNT scenario=$SCENARIO ready_ticks=$READY_TICKS capture_delay_ticks=$CAPTURE_DELAY_TICKS depth=${DEPTH_MIN:-default}-${DEPTH_MAX:-default} camera=${CAMERA_MODE:-default} motion=${TARGET_MOTION:-default} yaw=${TARGET_YAW_MODE:-default}"

"$ROOT_DIR/scripts/inworld_sparkyrage_capture.sh" "$WORLD_ID"

SESSION="$("$ROOT_DIR/scripts/find_latest_session.sh")"
if command -v uv >/dev/null 2>&1; then
  PYTHON_CMD=(uv run python)
else
  PYTHON_CMD=(python3)
fi

"${PYTHON_CMD[@]}" "$ROOT_DIR/detector/validate_session.py" "$SESSION"
"${PYTHON_CMD[@]}" "$ROOT_DIR/detector/export_yolo_dataset.py" "$SESSION" --output "$OUTPUT_DIR"

echo "AutoAim session: $SESSION"
echo "YOLO dataset: $OUTPUT_DIR/dataset.yaml"
