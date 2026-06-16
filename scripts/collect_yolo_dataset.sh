#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORLD_ID="${AUTOAIM_WORLD_ID:-autoaim_flat}"
CAPTURE_COUNT="${AUTOAIM_CAPTURE_COUNT:-100}"
SCENARIO="${AUTOAIM_SCENARIO:-sparkyrage_mixed_random}"
READY_TICKS="${AUTOAIM_SCENARIO_READY_TICKS:-10}"
CAPTURE_DELAY_TICKS="${AUTOAIM_SCENARIO_CAPTURE_DELAY_TICKS:-5}"
OUTPUT_DIR="${AUTOAIM_YOLO_OUTPUT:-$ROOT_DIR/data/yolo/autoaim_player}"

export AUTOAIM_CAPTURE_COUNT="$CAPTURE_COUNT"
export AUTOAIM_SCENARIO="$SCENARIO"
export AUTOAIM_SCENARIO_READY_TICKS="$READY_TICKS"
export AUTOAIM_SCENARIO_CAPTURE_DELAY_TICKS="$CAPTURE_DELAY_TICKS"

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
