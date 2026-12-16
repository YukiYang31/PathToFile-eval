#!/usr/bin/env bash
# Reproduces the true positives against the released jars of the subjects.
#
# Usage: repro/run.sh [subject...]     (default: every directory under repro/)
#
# For each subject, fetches the released jars that repro/<subject>/pom.xml names into
# repro/<subject>/lib, compiles repro/<subject>/Repro.java against them and runs it.  The output
# of a run is in repro/<subject>/out.log; this script prints the lines that Repro itself printed:
# for each case, the exception that the call threw and the frame that called Path.toFile().
#
# A subject whose release has files that are not on Maven Central lists their URLs in
# repro/<subject>/extra-urls.txt; they are fetched into repro/<subject>/extra.
#
# Requires java, javac, mvn and curl.
set -euo pipefail

cd "$(dirname "$0")"
[ $# -gt 0 ] || set -- $(for d in */; do echo "${d%/}"; done)

for subject in "$@"; do
  echo "=== $subject"
  (
    cd "$subject"
    [ -d lib ] || mvn -q -B dependency:copy-dependencies -DoutputDirectory=lib > mvn.log 2>&1
    if [ -f extra-urls.txt ]; then
      mkdir -p extra
      while read -r url; do
        [ -f "extra/${url##*/}" ] || curl -sSfL -o "extra/${url##*/}" "$url"
      done < extra-urls.txt
    fi
    rm -rf classes
    javac -nowarn -cp 'lib/*' -d classes Repro.java
    java -cp "classes:lib/*" Repro > out.log 2>&1 || true
    grep -E '^# |^[A-Za-z][^\[]*: |^    (at|caused by|called from) ' out.log |
      grep -v -E '^(WARNING|SLF4J)' || true
  )
done
