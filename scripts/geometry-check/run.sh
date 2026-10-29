#!/usr/bin/env bash
# Compile and run GeometryCheck against the real SailGeometry source.
#
# The mod has no JUnit source set (the test classpath would need Minecraft, and
# ModDevGradle only wires Minecraft into `main`), so this script compiles the
# actual source file instead. It is a developer check, not part of `build`.
#
# The classpath comes from Gradle: Minecraft's own libraries (DataFixerUpper,
# fastutil, guava...) are only known to the build, and Vec3's static initialiser
# needs them.
set -euo pipefail
cd "$(dirname "$0")/../.."

JAVA_HOME="${JAVA_HOME:-/d/Program Files/Java/jdk-21}"
OUT="build/geometry-check"

CP="$(bash scripts/dev-build.sh -q printCompileClasspath | grep -v '^$' | tail -1)"
if [ -z "$CP" ]; then
    echo "gradle printCompileClasspath returned nothing" >&2
    exit 1
fi

rm -rf "$OUT"
mkdir -p "$OUT"

# -proc:none: the classpath carries NeoForge/Mixin annotation processors that
# have nothing to do here and only print noise.
"$JAVA_HOME/bin/javac" -Xlint:all -proc:none -d "$OUT" -cp "$CP" \
    src/main/java/dev/sailworks/sail/SailGeometry.java \
    src/main/java/dev/sailworks/sail/SailMesh.java \
    scripts/geometry-check/GeometryCheck.java

# Windows JDKs use ';' as the classpath separator, and Gradle already printed
# absolute Windows paths, so the two can be concatenated as-is.
"$JAVA_HOME/bin/java" -cp "$OUT;$CP" GeometryCheck
