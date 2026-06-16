#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
find "$ROOT_DIR/data/sessions" -mindepth 1 -maxdepth 1 -type d | sort | tail -n 1
