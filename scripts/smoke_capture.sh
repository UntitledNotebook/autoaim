#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORLD_ID="${AUTOAIM_WORLD_ID:-autoaim_flat}"

export AUTOAIM_CAPTURE_COUNT="${AUTOAIM_CAPTURE_COUNT:-1}"
export AUTOAIM_SCENARIO="${AUTOAIM_SCENARIO:-player_mixed_random}"
export AUTOAIM_SCENARIO_READY_TICKS="${AUTOAIM_SCENARIO_READY_TICKS:-10}"
export AUTOAIM_SCENARIO_CAPTURE_DELAY_TICKS="${AUTOAIM_SCENARIO_CAPTURE_DELAY_TICKS:-5}"

exec "$ROOT_DIR/scripts/inworld_player_capture.sh" "$WORLD_ID" "$@"
