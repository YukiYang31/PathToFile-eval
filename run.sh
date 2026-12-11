#!/bin/bash
# Describes one subject program, or runs the PathToFile Checker on it.
#
#   ./run.sh count <subject>   describes the subject at its pinned commit.  Writes
#                                results/<subject>/counts.tsv   Java files, code lines, toFile()
#                                                               call sites and related counts
#                                results/<subject>/sites.tsv    each site that was counted
#   ./run.sh check <subject>   runs the checker on each unit of the subject.  Writes
#                                results/<subject>/unannotated.log   on the subject at its commit
#                                results/<subject>/annotated.log     with the annotations of
#                                                                    annotations/<subject>.patch,
#                                                                    if the subject has any
#
# Run setup.sh first.  The unannotated source is read from the pinned commit in
# subjects/<subject>.  The annotated source is the working tree of that clone, where setup.sh
# applied the patch.  Each unit of units.txt is compiled by its own javac run, with the source
# directories of the subject's other units on the source path; the logs of all units of a subject
# are concatenated, each preceded by a line "== unit <name>".
#
# The environment variable CF names a built Checker Framework (default: ../checker-framework).
# Requires javac, git and scc.

set -u
cd "$(dirname "$0")"
EVAL=$PWD
CF=${CF:-$EVAL/../checker-framework}

mode=${1:-}
subject=${2:-}
grep -q "^$subject|" subjects.txt || { echo "unknown subject: $subject" >&2; exit 2; }
root=$EVAL/subjects/$subject
out=$EVAL/results/$subject
mkdir -p "$out" "$EVAL/work/$subject"
common=(-encoding UTF-8 -nowarn -Xlint:none -Xmaxerrs 10000 -Xmaxwarns 10000)

# Copies the unannotated source (the pinned commit, without the patch) to a new temporary
# directory and prints that directory's name.
pinned_tree() {
  local dir
  dir=$(mktemp -d)
  git -C "$root" archive HEAD | tar -x -C "$dir"
  echo "$dir"
}

# Writes the Java files of the comma-separated source directories $2, under directory $1, to file
# $3.  An entry that starts with "!" is a file to leave out instead of a directory.
list_sources() {
  local d source_dirs excluded=()
  IFS=',' read -ra source_dirs <<< "$2"
  for d in "${source_dirs[@]}"; do
    [ "${d:0:1}" = '!' ] && excluded+=(-e "$1/${d:1}")
  done
  for d in "${source_dirs[@]}"; do
    [ "${d:0:1}" = '!' ] || find "$1/$d" -name '*.java' ! -name 'module-info.java'
  done | sort | { if [ ${#excluded[@]} -gt 0 ]; then grep -vxF "${excluded[@]}"; else cat; fi; } > "$3"
}

# Prints the source directories, under directory $1, of every unit of the subject except unit $2,
# joined by ":".
other_units() {
  grep "^$subject|" "$EVAL/units.txt" | awk -F'|' -v unit="$2" '$2 != unit { print $3 }' \
    | tr ',' '\n' | grep -v '^!' | sed "s#^#$1/#" | paste -sd:
}

# Prints the classpath of unit $1, followed by those of the subject's other units, which the
# classes that javac reads from the source path need.
unit_classpath() {
  local u
  cat "$EVAL/work/$subject/$1.cp"
  for u in $(grep "^$subject|" "$EVAL/units.txt" | cut -d'|' -f2); do
    [ "$u" = "$1" ] || printf ':%s' "$(cat "$EVAL/work/$subject/$u.cp")"
  done
}

# Runs the checker on every unit, reading the source tree $1, and writes the output to $2.
#   -Awarns     report checker errors as warnings, so that one run reports everything
#   -proc:only  type-check but write no class files
# The classpath is passed in the argument file, not on the command line: CheckerMain ignores a
# command-line -cp if an argument file merely contains the text "-cp" or "-classpath", which a
# source file name such as maven-resolver-transport-classpath/... does.
run_checker() {
  local start unit dirs procs opts sources args cp sourcepath
  start=$(date +%s)
  : > "$2"
  while IFS='|' read -r _ unit dirs _ _ _ procs opts; do
    sources=$EVAL/work/$subject/$unit.sources
    args=$EVAL/work/$subject/$unit.args
    cp="$(unit_classpath "$unit"):$CF/checker/dist/checker-qual.jar"
    list_sources "$1" "$dirs" "$sources"
    sourcepath=$(other_units "$1" "$unit")
    {
      echo "-cp"
      echo "$cp"
      if [ -n "$sourcepath" ]; then
        echo "-sourcepath"
        echo "$sourcepath"
      fi
      cat "$sources"
    } > "$args"
    echo "== unit $unit" >> "$2"
    # The processor path is given explicitly because CheckerMain derives it only from a
    # command-line classpath; extra processors such as Lombok are found on it.
    # shellcheck disable=SC2086  # $opts holds several options
    "$CF/checker/bin/javac" "${common[@]}" $opts -proc:only -processorpath "$cp" \
      -processor "${procs:+$procs,}org.checkerframework.checker.pathtofile.PathToFileChecker" \
      -Awarns "@$args" < /dev/null 2>&1 | sed "s#$1/##" >> "$2"
  done < <(grep "^$subject|" units.txt)
  echo "$(basename "$2"): $(($(date +%s) - start)) s," \
    "$(grep -cE '(^| )error: ' "$2") compile errors," \
    "$(grep -cE 'warning: \[' "$2") checker warnings"
  grep -E 'warning: \[' "$2"
}

case $mode in
  count)
    pinned=$(pinned_tree)
    log=$EVAL/work/$subject/count.log
    : > "$log"
    : > "$EVAL/work/$subject/checked-files.txt"
    mkdir -p "$EVAL/work/counter"
    javac -d "$EVAL/work/counter" "$EVAL/ToFileSites.java" || exit 1
    while IFS='|' read -r _ unit dirs _ _ _ procs opts; do
      sources=$EVAL/work/$subject/$unit.sources
      list_sources "$pinned" "$dirs" "$sources"
      cat "$sources" >> "$EVAL/work/$subject/checked-files.txt"
      cp=$(unit_classpath "$unit")
      sourcepath=$(other_units "$pinned" "$unit")
      # The counter runs after javac has attributed each class, which javac skips under
      # -proc:only, so this is a full compilation.  Its class files are not needed.
      rm -rf "$pinned/.classes" && mkdir "$pinned/.classes"
      echo "== unit $unit" >> "$log"
      # shellcheck disable=SC2086  # $opts holds several options
      javac "${common[@]}" $opts -proc:full -d "$pinned/.classes" -cp "$cp" \
        ${sourcepath:+-sourcepath "$sourcepath"} \
        -processorpath "$EVAL/work/counter:$cp" -processor "${procs:+$procs,}ToFileSites" \
        "@$sources" < /dev/null >> "$log" 2>&1
    done < <(grep "^$subject|" units.txt)
    grep -cE '(^| )error: ' "$log" | sed 's/^/compile errors: /'
    grep '^TOFILESITE' "$log" | cut -f2- | sed "s#$pinned/##" | sort -u > "$out/sites.tsv"
    {
      # Code lines are non-blank, non-comment lines, of exactly the files that are checked.
      xargs scc --no-cocomo --no-complexity -f csv < "$EVAL/work/$subject/checked-files.txt" \
        | awk -F, '$1 == "Java" { f += $8; c += $3 } END { print "Java files\t" f; print "code lines\t" c }'
      awk -F'\t' '{ n[$1]++ } END {
        printf "toFile call sites\t%d\n", n["CALL"]
        printf "Path implementations\t%d\n", n["IMPL"]
        printf "FileSystem subclasses\t%d\n", n["FSIMPL"]
        printf "declarations of type Path\t%d\n", n["DECL"]
      }' "$out/sites.tsv"
    } | tee "$out/counts.tsv"
    rm -rf "$pinned"
    ;;
  check)
    pinned=$(pinned_tree)
    run_checker "$pinned" "$out/unannotated.log"
    rm -rf "$pinned"
    patch=$EVAL/annotations/$subject.patch
    if [ -f "$patch" ]; then
      # Reversing the patch must be possible, which means that it is applied.
      if ! git -C "$root" apply --reverse --check "$patch"; then
        echo "annotations/$subject.patch is not applied in subjects/$subject." \
          "Delete that directory and rerun setup.sh." >&2
        exit 1
      fi
      run_checker "$root" "$out/annotated.log"
    fi
    ;;
  *) echo "unknown mode: $mode" >&2; exit 2 ;;
esac
