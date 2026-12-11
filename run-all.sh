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

# A type.anno.before.modifier warning is about where the subject's source writes a type annotation
# of another tool (such as @Nullable), not about paths, so it is counted separately.
style='warning: \[type\.anno\.before\.modifier\]'

# Prints the number of checker warnings in log file $1, without the style warnings.
warnings() {
  grep -E 'warning: \[' "$1" | grep -cvE "$style" || true
}

# Prints the number of matches of extended regex $2 in the lines that patch $1 adds, other than
# import statements.
added() {
  grep '^+' "$1" | grep -vE '^\+\+\+|^\+import ' | grep -oE "$2" | wc -l
}

{
  printf 'subject\tJava files\tcode lines\ttoFile call sites'
  printf '\tPath implementations\tFileSystem subclasses\tdeclarations of type Path'
  printf '\tstyle warnings\twarnings without annotations\tqualifiers written'
  printf '\tclass-level defaults\twarnings with annotations\n'
  for subject in $subjects; do
    dir=results/$subject
    printf '%s\t%s' "$subject" "$(cut -f2 "$dir/counts.tsv" | paste -s)"
    printf '\t%s' "$(grep -cE "$style" "$dir/unannotated.log" || true)"
    printf '\t%s' "$(warnings "$dir/unannotated.log")"
    patch=annotations/$subject.patch
    if [ -f "$patch" ]; then
      # A few annotations are written with the qualifier's fully qualified name.
      printf '\t%s\t%s\t%s\n' \
        "$(added "$patch" '@([a-z]+\.)*(Maybe|Poly)?ToFileSupported')" \
        "$(added "$patch" '@DefaultQualifier\(')" "$(warnings "$dir/annotated.log")"
    else
      # No annotations: the annotated source is the unannotated source.
      printf '\t0\t0\t%s\n' "$(warnings "$dir/unannotated.log")"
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
