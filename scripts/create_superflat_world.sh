#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SERVER_JAR="${SERVER_JAR:-$HOME/.gradle/caches/fabric-loom/1.21.11/minecraft-server.jar}"
WORK_DIR="$ROOT_DIR/run/servergen"
WORLD_ID="${1:-autoaim_flat}"
CLIENT_SAVES="$ROOT_DIR/run/client/saves"
DEST="$CLIENT_SAVES/$WORLD_ID"
FORCE_RECREATE="${AUTOAIM_FORCE_WORLD_RECREATE:-0}"

mkdir -p "$CLIENT_SAVES"
if [[ "$FORCE_RECREATE" != "1" && "$FORCE_RECREATE" != "true" && -d "$DEST" ]]; then
  echo "$DEST"
  exit 0
fi

mkdir -p "$WORK_DIR"
rm -f "$WORK_DIR/logs/latest.log" "$WORK_DIR/servergen.stdout.log"

cat > "$WORK_DIR/eula.txt" <<'EOF'
eula=true
EOF

cat > "$WORK_DIR/server.properties" <<EOF
level-name=$WORLD_ID
level-type=minecraft:flat
gamemode=creative
difficulty=peaceful
spawn-animals=false
spawn-monsters=false
spawn-npcs=false
generate-structures=false
allow-flight=true
online-mode=false
max-players=4
enable-command-block=true
EOF

if [[ ! -f "$SERVER_JAR" ]]; then
  echo "Missing Minecraft server jar: $SERVER_JAR" >&2
  echo "Run ./scripts/smoke_capture.sh or Gradle once so Fabric Loom downloads Minecraft." >&2
  exit 1
fi

SERVER_STDIN="$WORK_DIR/server.stdin.$$"
mkfifo "$SERVER_STDIN"
(
  cd "$WORK_DIR"
  java -jar "$SERVER_JAR" nogui < "$SERVER_STDIN" > "$WORK_DIR/servergen.stdout.log" 2>&1
) &
SERVER_PID="$!"
exec 3> "$SERVER_STDIN"

cleanup() {
  exec 3>&- 2>/dev/null || true
  if kill -0 "$SERVER_PID" 2>/dev/null; then
    kill "$SERVER_PID" 2>/dev/null || true
  fi
  rm -f "$SERVER_STDIN"
}
trap cleanup EXIT

for _ in $(seq 1 90); do
  if [[ -f "$WORK_DIR/logs/latest.log" ]] && grep -q "Done (" "$WORK_DIR/logs/latest.log"; then
    break
  fi
  sleep 1
done

if [[ ! -d "$WORK_DIR/$WORLD_ID" ]]; then
  echo "World was not generated at $WORK_DIR/$WORLD_ID" >&2
  exit 1
fi

printf 'stop\n' >&3 2>/dev/null || true
exec 3>&- 2>/dev/null || true
for _ in $(seq 1 10); do
  if ! kill -0 "$SERVER_PID" 2>/dev/null; then
    break
  fi
  sleep 1
done
if kill -0 "$SERVER_PID" 2>/dev/null; then
  kill "$SERVER_PID" 2>/dev/null || true
fi
wait "$SERVER_PID" || true
trap - EXIT
rm -f "$SERVER_STDIN"

TMP_DEST="$CLIENT_SAVES/$WORLD_ID.tmp.$(date +%Y%m%d_%H%M%S)"
cp -a "$WORK_DIR/$WORLD_ID" "$TMP_DEST"
if [[ -e "$DEST" ]]; then
  mv "$DEST" "$CLIENT_SAVES/$WORLD_ID.backup.$(date +%Y%m%d_%H%M%S)"
fi
mv "$TMP_DEST" "$DEST"

echo "$DEST"
