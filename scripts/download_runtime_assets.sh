#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
MODS_DIR="$ROOT_DIR/downloads/mods"
GRADLE_DIR="$ROOT_DIR/tools/gradle"
META_DIR="$ROOT_DIR/tmp/metadata"

mkdir -p "$MODS_DIR" "$GRADLE_DIR" "$META_DIR"

FABRIC_API_JAR="fabric-api-0.141.4+1.21.11.jar"
FABRIC_API_URL="https://cdn.modrinth.com/data/P7dR8mSH/versions/5zJNhXV2/fabric-api-0.141.4%2B1.21.11.jar"
FABRIC_API_SHA512="c092d48c6453bec3264f80f6a35bb334aba3112b5cd6c0e0b2676ce4d81e702cb1e522337f3a732348e757cc2226da3c601a314ae8766334f16af71a13bcc98d"

CARPET_JAR="fabric-carpet-1.21.11-1.4.194+v251223.jar"
CARPET_URL="https://cdn.modrinth.com/data/TQTTVgYE/versions/HzPcczDK/fabric-carpet-1.21.11-1.4.194%2Bv251223.jar"
CARPET_SHA512="1135807e44b34a628c89674a4df94d617120aea932c24c7d4a375410103884e94713b4252d29035d1722d149cc65465afef24eafbfc476c51bc64b6fffff57e0"

download_if_missing() {
  local url="$1"
  local target="$2"
  if [[ ! -s "$target" ]]; then
    curl -L "$url" -o "$target"
  fi
}

download_if_missing "$FABRIC_API_URL" "$MODS_DIR/$FABRIC_API_JAR"
download_if_missing "$CARPET_URL" "$MODS_DIR/$CARPET_JAR"

printf '%s  %s\n' "$FABRIC_API_SHA512" "$MODS_DIR/$FABRIC_API_JAR" | sha512sum -c -
printf '%s  %s\n' "$CARPET_SHA512" "$MODS_DIR/$CARPET_JAR" | sha512sum -c -

GRADLE_VERSION="9.5.0"
GRADLE_ZIP="$GRADLE_DIR/gradle-$GRADLE_VERSION-bin.zip"
GRADLE_HOME="$GRADLE_DIR/gradle-$GRADLE_VERSION"
if [[ ! -x "$GRADLE_HOME/bin/gradle" ]]; then
  download_if_missing "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip" "$GRADLE_ZIP"
  unzip -q -o "$GRADLE_ZIP" -d "$GRADLE_DIR"
fi

echo "Gradle: $GRADLE_HOME/bin/gradle"
echo "Mods: $MODS_DIR"
