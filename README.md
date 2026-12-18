# PathToFile Checker: evaluation on seven libraries

This directory runs the PathToFile Checker on seven open-source Java libraries
and records what it reports.

## The checker

The PathToFile Checker is not yet part of a Checker Framework release. It is in
two open pull requests, and this evaluation requires both:

| Pull request | Contents | Commit used |
|---|---|---|
| [typetools/checker-framework#8808](https://github.com/typetools/checker-framework/pull/8808) | the checker | `db8328a541` |
| [typetools/jdk#306](https://github.com/typetools/jdk/pull/306) | its annotations in the annotated JDK | `0b5388176e6` |

The branch of both pull requests is `to-file-supported`, in
`mernst/checker-framework` and `mernst/jdk`. The Checker Framework build uses
the annotated JDK in the sibling directory `jdk`, so clone the two side by side
and build:

```sh
git clone -b to-file-supported https://github.com/mernst/checker-framework.git
git clone -b to-file-supported --depth 1 https://github.com/mernst/jdk.git
(cd checker-framework && ./gradlew assembleForJavac)
```

The scripts here use `checker/bin/javac` and `checker/dist/checker-qual.jar`
from that build. They look for it in `../checker-framework`, which is where it
is if this directory is next to the two above. Set the environment variable
`CF` to use another location.

## Reproducing

```sh
./run-all.sh
```

This fetches the seven libraries at fixed commits (each library's default
branch as of 2026-12-01), counts and type-checks each one, and rewrites
`summary.csv` and every file in `results/`. If the run reproduces,
`git status` shows no change afterwards, except in the `GitHub stars` and
`last commit` columns of `summary.csv`: these are read from GitHub at run
time, the last commit being the latest on each library's default branch.
spring-boot-loader is one module of Spring Boot, so its stars are those of
the whole Spring Boot repository. On a 32-core machine it took 4
minutes with the libraries already fetched and their classpaths resolved; the
first run also fetches and resolves, which took roughly 7 minutes more.

To run one library: `./setup.sh <subject>`, then `./run.sh count <subject>` and
`./run.sh check <subject>`. The subject names are in `subjects.txt`.

```sh
./repro/run.sh
```

This runs the latest released jars of Liquibase, maven-resolver,
spring-boot-loader, Hutool and bundletool and prints each
`UnsupportedOperationException` that `ANALYSIS.md` reports as reproduced (62
of the 70 true positives), with the line that called `toFile()`. To run one
library: `./repro/run.sh <subject>`. It needs the network: besides the jars
from Maven Central, it downloads the 32 MB `bundletool-all-1.18.3.jar` from
GitHub, and the maven-resolver case that uses Sigstore downloads the public
Sigstore trust root into `~/.sigstore-java`. It takes about 10 seconds once
the jars are there.

### Other requirements

| Tool | Version used | Used for |
|---|---|---|
| JDK (`java`, `javac` on the path) | 25 | running the checker, the counter and the reproductions |
| JDK 17, in `JAVA17_HOME` | 17 | bundletool's Gradle wrapper, which does not run on JDK 25 |
| git | 2.52 | fetching the libraries |
| Maven | 3.9.9 | resolving compile classpaths and the jars of the reproductions |
| curl | 8 | reading each library's GitHub stars; the one jar of the reproductions that is not on Maven Central |
| [scc](https://github.com/boyter/scc) | 3.7.0 | counting code lines |

JUnit, fabric-loader, spring-boot-loader and bundletool resolve their
classpaths with their own Gradle wrappers, which download Gradle.

## What is in this directory

Everything here was written by an AI assistant (Claude) directed by the
authors. The files are of three kinds, kept apart because they need different
amounts of trust.

### 1. Scripts and their fixed inputs

These decide nothing. They can be read and rerun.

| Path | Contents |
|---|---|
| `subjects.txt` | The seven libraries: repository, default branch, commit (the branch's last commit on or before 2026-12-01) |
| `units.txt` | Which source directories of each library are checked, how the classpath is obtained, and the extra jars, annotation processors and javac options that a few libraries need |
| `setup.sh` | Fetches each library at its commit, applies its patch from `annotations/`, and resolves its classpaths |
| `run.sh` | `count` describes one library; `check` runs the checker on it |
| `run-all.sh` | Runs the two scripts above on every library and writes `summary.csv` |
| `ToFileSites.java` | The javac plugin that `run.sh count` uses to find `toFile()` call sites (calls and method references) and the other counted sites |
| `repro/run.sh`, `repro/<subject>/Repro.java`, `repro/<subject>/pom.xml`, `repro/bundletool/extra-urls.txt` | Programs that run the latest released jars and make the reported `toFile()` calls throw |

### 2. Results: output of the scripts

Nothing in `summary.csv` or `results/` was written or edited by hand or by the
AI assistant. `./run-all.sh` regenerates all of it. Three columns of
`summary.csv` (true positives, false positives of the PathToFile Checker,
false positives of the Checker Framework) count the comments in
`annotations/`, which are judgments (see below).

| Path | Contents |
|---|---|
| `summary.csv` | One row per library, and a total |
| `results/<subject>/counts.tsv` | Java files, code lines, `toFile()` call sites, `Path` implementations, `FileSystem` subclasses, declarations of type `Path` |
| `results/<subject>/sites.tsv` | Each site behind those counts, with file and line |
| `results/<subject>/unannotated.log` | Checker output on the library at its commit |
| `results/<subject>/annotated.log` | Checker output with `annotations/<subject>.patch` applied, run with `-AwarnUnneededSuppressions`. No warning means each remaining warning is suppressed and each suppression is needed; `run-all.sh` stops if there is one. |

Counts, `sites.tsv` and `unannotated.log` use the line numbers of the checked
commit; `annotated.log` those of the patched source.

### 3. Judgments made by the AI assistant

These are claims, not measurements.

| Path | Contents | How to check it |
|---|---|---|
| `annotations/<subject>.patch` | Diffs against the checked commit with the annotations added to each library and a `@SuppressWarnings` for each warning that remains, commented `true positive`, `false positive` (of the PathToFile Checker) or `false positive (Checker Framework)`. No script generates or changes them; `setup.sh` applies them as they are, and `run-all.sh` counts the annotations and the three kinds of comment. | Read the diffs. Each added line is a suppression with its comment, or differs from the original line only in annotations, imports and line breaks. `ANALYSIS.md` gives the reason for each classification. |
| `ANALYSIS.md` | The procedure, the classification of each remaining warning as a true or false positive, and the effort | Its counts are those of `summary.csv`. Its reasons can be read against the library source in `subjects/`, and `repro/run.sh` reruns the reproductions. |

### Not kept

`subjects/` (the fetched libraries), `work/` (classpaths and file lists) and
`repro/<subject>/lib`, `extra`, `classes`, `out.log` and `mvn.log` (downloaded
jars, compiled reproductions and their output) are created by the scripts.
