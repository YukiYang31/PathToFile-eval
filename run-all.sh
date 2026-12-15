#!/bin/bash
# Reproduces everything in results/ and summary.csv: fetches the subject programs, counts and
# checks each one, and writes summary.csv, one row per subject.
#
# See README.md for what must be installed.

set -eu
cd "$(dirname "$0")"

./setup.sh
subjects=$(grep -v '^#' subjects.txt | cut -d'|' -f1)
for subject in $subjects; do
  echo "== $subject"
  ./run.sh count "$subject"
  ./run.sh check "$subject"
done

# Prints the number of checker warnings in log file $1.
warnings() {
  grep -cE 'warning: \[' "$1" || true
}

# Prints the number of matches of extended regex $2 in the lines that patch $1 adds, other than
# import statements and suppressions, whose comments may name a qualifier.
added() {
  grep '^+' "$1" | grep -vE '^\+\+\+|^\+import |@SuppressWarnings\(' | grep -oE "$2" | wc -l
}

# Prints the number of warnings that the @SuppressWarnings lines of patch $1 classify as $2:
#   true       a true positive                                // true positive: ...
#   false      a false positive of the PathToFile Checker     // false positive: ...
#   framework  a false positive that the Checker Framework    // false positive (Checker Framework): ...
#              causes for any checker built on it
# A suppression counts as one warning, or as N if the parentheses say "N warnings", as in
# "// false positive (Checker Framework, 2 warnings): ...".
classified() {
  grep -E '^\+.*@SuppressWarnings\(.*// (true|false) positive' "$1" | awk -v want="$2" '
    {
      $0 = substr($0, match($0, /\/\/ (true|false) positive/) + 3)
      kind = $1
      note = match($0, /^(true|false) positive \([^)]*\)/) ? substr($0, 1, RLENGTH) : ""
      if (kind == "false" && note ~ /Checker Framework/) kind = "framework"
      n += (kind != want) ? 0 : match(note, /[0-9]+ warnings/) ? substr(note, RSTART) + 0 : 1
    }
    END { print n + 0 }'
}

# With its suppressions, a subject must give no warning.
for subject in $subjects; do
  log=results/$subject/annotated.log
  if [ -f "$log" ] && [ "$(warnings "$log")" -ne 0 ]; then
    echo "$subject: results/$subject/annotated.log has warnings that are not suppressed" >&2
    exit 1
  fi
done

{
  printf 'subject\tJava files\tcode lines\ttoFile call sites'
  printf '\tPath implementations\tFileSystem subclasses\tdeclarations of type Path'
  printf '\twarnings without annotations\tqualifiers written\tclass-level defaults'
  printf '\ttrue positives\tfalse positives of the PathToFile Checker'
  printf '\tfalse positives of the Checker Framework\n'
  for subject in $subjects; do
    dir=results/$subject
    printf '%s\t%s' "$subject" "$(cut -f2 "$dir/counts.tsv" | paste -s)"
    printf '\t%s' "$(warnings "$dir/unannotated.log")"
    patch=annotations/$subject.patch
    if [ -f "$patch" ]; then
      # A few annotations are written with the qualifier's fully qualified name.
      printf '\t%s\t%s\t%s\t%s\t%s\n' \
        "$(added "$patch" '@([a-z]+\.)*(Maybe|Poly)?ToFileSupported')" \
        "$(added "$patch" '@DefaultQualifier\(')" \
        "$(classified "$patch" true)" "$(classified "$patch" false)" \
        "$(classified "$patch" framework)"
    else
      # No patch: nothing was annotated or classified.
      printf '\t0\t0\t0\t0\t0\n'
    fi
  done
} | awk -F'\t' -v OFS=',' '
  NR > 1 { for (i = 2; i <= NF; i++) total[i] += $i }
  # Writes CSV: a field that contains a comma or a double quote is quoted, its quotes doubled.
  {
    for (i = 1; i <= NF; i++) {
      if ($i ~ /[",]/) {
        gsub(/"/, "\"\"", $i)
        $i = "\"" $i "\""
      }
    }
    $1 = $1
    print
  }
  END { printf "total"; for (i = 2; i <= NF; i++) printf ",%d", total[i]; printf "\n" }
' > summary.csv

echo "== summary.csv"
cat summary.csv
