#!/bin/sh
# Geometry / index only; compile-only JSON stubs throw if exercised.
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
SOURCE_ROOT=${1:-$ROOT}; src="$SOURCE_ROOT/app/src/main/java/ru/folio/notes"
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT HUP INT TERM
compile(){ if command -v javac >/dev/null 2>&1; then javac "$@"; else java -m jdk.compiler/com.sun.tools.javac.Main "$@"; fi; }
compile -source 8 -target 8 -encoding UTF-8 -d "$work" "$ROOT"/tests/canvas-perf-stubs/org/json/*.java "$src"/Ink.java "$src"/InkGeometry.java "$src"/CanvasViewport.java "$src"/SpatialIndex.java "$src"/StrokeChunks.java "$src"/EraserDamage.java "$ROOT"/app/src/main/java/ru/folio/notes/SelectionLayerBands.java "$ROOT"/tests/CanvasTests.java "$ROOT"/tests/EraserOverlapTests.java "$ROOT"/tests/SpatialPerformanceTests.java
for test in CanvasTests EraserOverlapTests SpatialPerformanceTests; do java -Xms256m -Xmx1g -Djava.awt.headless=true -cp "$work" "ru.folio.notes.$test"; done
if [ "$SOURCE_ROOT" = "$ROOT" ]; then compile -source 8 -target 8 -encoding UTF-8 -cp "$work" -d "$work" "$ROOT"/tests/CanvasIncrementalTests.java "$ROOT"/tests/DenseEraserPerformanceTests.java; java -Xms256m -Xmx1g -cp "$work" ru.folio.notes.CanvasIncrementalTests; java -Xms256m -Xmx1g -cp "$work" ru.folio.notes.DenseEraserPerformanceTests; fi
