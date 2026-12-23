#!/bin/sh
# Pure Java benchmark using actual Ink + geometry. Does not require Android SDK.
set -eu
cd "$(dirname "$0")/.."
ROOT="$PWD"
BASELINE="${1:-}"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
# Headless visual fixtures write only to this temporary directory.
export XDG_CACHE_HOME="$WORK/cache"; mkdir "$XDG_CACHE_HOME"
compile() {
    if command -v javac >/dev/null 2>&1; then javac "$@"; else java -m jdk.compiler/com.sun.tools.javac.Main "$@"; fi
}
one() {
    label="$1"; src="$2/app/src/main/java/ru/folio/notes"; out="$WORK/$label"; mkdir "$out"
    compile -source 8 -target 8 -encoding UTF-8 -d "$out" $(find tests/handwriting-performance -name '*.java' -type f) \
        "$src/Ink.java" "$src/InkGeometry.java" "$src/CursiveJoin.java" "$src/PersonalHandwriting.java" "$src/SyntheticGlyphCatalog.java" \
        "$src/ShapeRecognizer.java" "$src/PolygonFitter.java" "$src/ShapeTemplates.java" "$src/RotationHistory.java" \
        tests/ExtendedShapeTests.java tests/CursiveJoinTests.java
    echo "===== $label ====="
    java -Djava.awt.headless=true -cp "$out" ru.folio.notes.ExtendedShapeTests "$WORK/$label.png"
    java -cp "$out" ru.folio.notes.CursiveJoinTests
    java -cp "$out" ru.folio.notes.CalibrationEvidenceHarness
    java -Xms128m -Xmx512m -Djava.awt.headless=true -cp "$out" ru.folio.notes.HandwritingPerformanceHarness "${BENCH:-}" | tee "$WORK/$label.txt"
}
if [ -n "$BASELINE" ]; then one baseline "$BASELINE"; fi
one candidate "$ROOT"
if [ -n "$BASELINE" ]; then
    grep '^DIFF ' "$WORK/baseline.txt" > "$WORK/base.diff"
    grep '^DIFF ' "$WORK/candidate.txt" > "$WORK/candidate.diff"
    cmp "$WORK/base.diff" "$WORK/candidate.diff"
    echo "PASS: exact differential equality with baseline"
fi
