#!/usr/bin/env bash
# Reproduces the true positives against the released jars of the subjects.
#
# Usage: repro/run.sh [subject...]     (default: every directory under repro/)
#
# For each subject, fetches the released jars that repro/<subject>/pom.xml names into
# repro/<subject>/lib, compiles repro/<subject>/Repro.java against them and runs it.  The output
# of a run is in repro/<subject>/out.log; this script prints the lines that Repro itself printed
# and, for each UnsupportedOperationException in the log, the frames in the subject's own code.
#
# Requires java, javac and mvn.
set -euo pipefail

cd "$(dirname "$0")"
[ $# -gt 0 ] || set -- $(for d in */; do echo "${d%/}"; done)

for subject in "$@"; do
  echo "=== $subject"
  (
    cd "$subject"
    [ -d lib ] || mvn -q -B dependency:copy-dependencies -DoutputDirectory=lib > mvn.log 2>&1
    rm -rf classes
    javac -nowarn -cp 'lib/*' -d classes Repro.java
    java -Dorg.slf4j.simpleLogger.defaultLogLevel=debug -cp "classes:lib/*" Repro > out.log 2>&1 || true
    grep -A1 -E '^[A-Za-z][^\[]*: ' out.log | grep -v -E '^(\[|--|WARNING|SLF4J)' || true
    echo "--- frames of the subject under each UnsupportedOperationException in out.log:"
    awk '/UnsupportedOperationException/ { n = 8 }
         n > 0 { n--; if ($0 ~ /^\tat / && $0 !~ /at (java\.|jdk\.|com\.google\.common\.jimfs|Repro)/) print }' out.log |
      sort | uniq -c
    grep -E 'Failed \(UnsupportedOperationException\)' out.log | sed -E 's/^\[[^]]*\] //' | cut -c1-200 || true
  )
done
