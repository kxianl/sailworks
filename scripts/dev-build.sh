#!/usr/bin/env bash
# Convenience wrapper for this machine: the Gradle distribution is unpacked
# locally and the NeoForged maven needs the mirror init script (see README).
set -euo pipefail
cd "$(dirname "$0")/.."
GRADLE="${GRADLE_BIN:-/e/document/_tools/gradle-dist/gradle-8.10.2/bin/gradle}"
exec "$GRADLE" -I scripts/neoforged-mirror.init.gradle "$@" --console=plain
