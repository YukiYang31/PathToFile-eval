#!/bin/bash
# Fetches the subject programs listed in subjects.txt and resolves the classpath of each unit in
# units.txt.
#
# For each subject:
#   1. fetches its pinned commit into subjects/<name> and applies annotations/<name>.patch (the
#      annotations and warning suppressions), if the subject has one (both skipped if
#      subjects/<name> already exists);
#   2. checks that subjects/<name> is at the pinned commit;
#   3. writes the compile classpath of each of its units to work/<name>/<unit>.cp (skipped if that
#      file already exists).
#
# Usage: ./setup.sh [subject ...]    (default: every subject)
#
# Requires git, Maven, and a JDK that the subjects' Gradle wrappers accept.  Nothing is built:
# run.sh calls javac directly.

set -eu
cd "$(dirname "$0")"
EVAL=$PWD
mkdir -p subjects work

# A Gradle init script.  For every project with a "main" source set, task printCompileClasspath
# writes the compile classpath of that source set to <cpOut>/<project path>.cp, leaving out
# entries inside the build (other projects' outputs).
cat > work/print-classpath.gradle << 'EOF'
allprojects {
  tasks.register('printCompileClasspath') {
    doLast {
      def ss = project.extensions.findByName('sourceSets')
      if (ss == null || ss.findByName('main') == null) {
        return
      }
      def root = project.rootDir.canonicalPath
      def cp = ss.main.compileClasspath.files.findAll { !it.canonicalPath.startsWith(root) }
      def name = project.path == ':' ? 'root' : project.path.substring(1).replace(':', '_')
      def dir = new File(project.property('cpOut'))
      dir.mkdirs()
      new File(dir, name + '.cp').text = cp.join(File.pathSeparator)
    }
  }
}
EOF

wanted=("$@")
is_wanted() {
  [ ${#wanted[@]} -eq 0 ] && return 0
  local w
  for w in "${wanted[@]}"; do [ "$w" = "$1" ] && return 0; done
  return 1
}

# Reads classpath entries, one per line, and writes them joined by ":".  When several modules
# depend on different versions of one artifact, only the highest version is kept, as a build
# would do.  An entry's artifact is its directory in the Maven repository
# (.../group/artifact/version/file.jar) or in the Gradle cache
# (.../group/artifact/version/hash/file.jar), plus its file name without the version, so that
# jars with different classifiers stay distinct.
join_classpath() {
  grep -v '^$' | LC_ALL=C sort -u | awk -F/ '{
      v = ($0 ~ /\/files-2\.1\//) ? NF - 2 : NF - 1
      key = ""; for (i = 1; i < v; i++) key = key "/" $i
      name = $NF; gsub($v, "", name)
      print key "/" name "\t" $v "\t" $0
    }' \
    | LC_ALL=C sort -t$'\t' -k1,1 -k2,2V \
    | awk -F'\t' '{ last[$1] = $3 } END { for (k in last) print last[k] }' \
    | LC_ALL=C sort | paste -sd: | tr -d '\n'
}

grep -v '^#' subjects.txt | while IFS='|' read -r name repo branch commit gradle_java; do
  is_wanted "$name" || continue
  root=subjects/$name
  if [ ! -d "$root" ]; then
    git init -q "$root"
    git -C "$root" remote add origin "https://github.com/$repo.git"
    git -C "$root" fetch -q --depth 1 origin "$commit"
    git -C "$root" checkout -q FETCH_HEAD
    if [ -f "annotations/$name.patch" ]; then
      git -C "$root" apply "$EVAL/annotations/$name.patch"
    fi
  fi
  actual=$(git -C "$root" rev-parse HEAD)
  if [ "$actual" != "$commit" ]; then
    echo "$root is at commit $actual, expected $commit ($branch)" >&2
    exit 1
  fi
  mkdir -p "work/$name"

  # Gradle subjects: one Gradle run prints the classpath of every project.  The init script reads
  # each project when its task runs, which the configuration cache and isolated projects (enabled
  # by JUnit's build) do not allow, so both are turned off.
  if grep -q "^$name|[^|]*|[^|]*|gradle|" units.txt \
      && ! ls "work/$name/gradle/"*.cp > /dev/null 2>&1; then
    gradle_env=()
    if [ -n "$gradle_java" ]; then
      var=JAVA${gradle_java}_HOME
      [ -n "${!var:-}" ] || { echo "$name: set $var to a JDK $gradle_java" >&2; exit 1; }
      gradle_env=(env "JAVA_HOME=${!var}")
    fi
    (cd "$root" && "${gradle_env[@]}" ./gradlew -q --no-configuration-cache \
        -Dorg.gradle.unsafe.isolated-projects=false \
        -I "$EVAL/work/print-classpath.gradle" -PcpOut="$EVAL/work/$name/gradle" \
        printCompileClasspath < /dev/null) \
      > "work/$name/gradle.log" 2>&1 \
      || { echo "$name: Gradle failed, see work/$name/gradle.log" >&2; exit 1; }
  fi

  grep "^$name|" units.txt | while IFS='|' read -r _ unit _ method arg extra _; do
    cp=work/$name/$unit.cp
    [ -s "$cp" ] && continue
    case $method in
      mvn)
        # One mvn run per module (cached in work/<name>/mvn/), then the classpaths are joined.
        mkdir -p "work/$name/mvn"
        IFS=',' read -ra modules <<< "$arg"
        for m in "${modules[@]}"; do
          f=work/$name/mvn/${m//\//_}.cp
          [ -f "$f" ] && continue
          (cd "$root/$m" \
            && mvn -q -B dependency:build-classpath -DincludeScope=compile \
              -Dmdep.outputFile="$EVAL/$f" < /dev/null > "$EVAL/$f.log" 2>&1) \
            || { echo "$name/$unit: Maven failed, see $f.log" >&2; exit 1; }
          touch "$f"
        done
        for m in "${modules[@]}"; do
          tr ':' '\n' < "work/$name/mvn/${m//\//_}.cp"
          echo
        done | join_classpath > "$cp"
        ;;
      mvn-reactor)
        # One Maven run in the reactor, in which each module writes its classpath to
        # target/classpath.txt in its own directory.  Maven resolves a module of the reactor only
        # once the build has reached the module's compile phase, so the phases up to compile run,
        # with the compilation itself skipped.  spotless.check.skip: the annotated source is not
        # formatted as the build requires.
        IFS=',' read -ra modules <<< "$arg"
        (cd "$root" \
          && mvn -q -B -pl "$arg" -am -Dmaven.main.skip=true -Dspotless.check.skip=true \
            compile dependency:build-classpath \
            -DincludeScope=compile -Dmdep.outputFile=target/classpath.txt \
            < /dev/null > "$EVAL/work/$name/$unit.mvn.log" 2>&1) \
          || { echo "$name/$unit: Maven failed, see work/$name/$unit.mvn.log" >&2; exit 1; }
        for m in "${modules[@]}"; do
          tr ':' '\n' < "$root/$m/target/classpath.txt"
          echo
        done | grep -v "^$EVAL/$root/" | join_classpath > "$cp"
        ;;
      gradle)
        IFS=',' read -ra projects <<< "$arg"
        for p in "${projects[@]}"; do
          f=work/$name/gradle/${p//:/_}.cp
          [ -f "$f" ] || { echo "$name/$unit: no classpath for Gradle project $p" >&2; exit 1; }
          tr ':' '\n' < "$f"
          echo
        done | join_classpath > "$cp"
        ;;
      *) echo "unknown classpath method: $method" >&2; exit 1 ;;
    esac
    # Extra artifacts, each resolved without its dependencies and appended to the classpath.
    if [ -n "$extra" ]; then
      IFS=',' read -ra coords <<< "$extra"
      for c in "${coords[@]}"; do
        IFS=':' read -r g a v <<< "$c"
        mvn -q -B dependency:get -Dartifact="$c" -Dtransitive=false \
          -DremoteRepositories=https://repo.maven.apache.org/maven2,https://maven.google.com,https://maven.fabricmc.net \
          < /dev/null \
          > "work/$name/$unit.extra.log" 2>&1 \
          || { echo "$name/$unit: cannot fetch $c, see work/$name/$unit.extra.log" >&2; exit 1; }
        jar=${MAVEN_REPO:-$HOME/.m2/repository}/${g//.//}/$a/$v/$a-$v.jar
        if [ -s "$cp" ]; then
          printf ':%s' "$jar" >> "$cp"
        else
          printf '%s' "$jar" > "$cp"
        fi
      done
    fi
  done
  echo "$name $actual"
done
