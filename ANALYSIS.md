# PathToFile Checker on seven libraries: analysis

Last run on 2026-12-14, on JDK 25, with the PathToFile Checker of these two
pull requests, unmodified:

- [typetools/checker-framework#8808](https://github.com/typetools/checker-framework/pull/8808),
  at commit `db8328a541`
- [typetools/jdk#306](https://github.com/typetools/jdk/pull/306), the
  annotated JDK, at commit `0b5388176e6`

The checker's own tests (`./gradlew :checker:test --tests '*PathToFileTest'`,
10 tests) pass at these commits.

## Procedure

1. Run the checker on the unannotated library.
2. For each warning, add an annotation if one resolves it **and the annotation
   is true**. `@MaybeToFileSupported` goes on a `Path` that can be on a file
   system other than the default one: a path inside a zip or jar, a path of
   the library's own `Path` implementation, or a path that the library's
   documentation says may be on any file system. Count the annotation.
3. Follow the warnings that the new annotations cause, and annotate again,
   until no true annotation removes a warning.
4. Do not annotate a `Path` as `@MaybeToFileSupported` only because it comes
   from `Paths.get(URI)` when the surrounding code or documentation shows that
   the URI has the `file` scheme. The warning stays and is a false positive.
5. Classify each warning that stays:
   - **true positive**: the `toFile()` call that the warning is about can throw
     `UnsupportedOperationException` in a use that the library supports, and
     the exception is not caught;
   - **false positive of the Checker Framework**: the framework, on which the
     checker is built, gives the same warning with another checker. Either the
     Tainting Checker reports it at the same place, or the warning does not
     depend on the checker (`type.anno.before.modifier`), or the Tainting
     Checker reports it on a small class with the same code pattern;
   - **false positive of the PathToFile Checker**: any other warning.
6. Suppress each warning that stays with a `@SuppressWarnings` on the
   enclosing method, commented `// true positive: ...`,
   `// false positive: ...` (the PathToFile Checker's) or
   `// false positive (Checker Framework): ...` (in
   `annotations/<subject>.patch`, with the annotations). A suppression covers
   one warning, or the number that its comment gives, as in
   `// true positive (2 warnings): ...`, when it covers several with the same
   classification. Two kinds of warning have their suppression elsewhere:
   - where one method has a true positive and a false positive (the two `run`
     methods in maven-resolver's `WagonTransporter.java`), it is on the local
     variable declaration;
   - for `type.anno.before.modifier`, which is about a field or method
     declaration, it is on the enclosing class (or on the enclosing method,
     for a field of an anonymous class). On the declaration itself, a
     `@SuppressWarnings` changes the order of the annotations that the
     warning is about.
7. Run the checker on the annotated library with `-AwarnUnneededSuppressions`.
   It reports no warning, so each suppression matches a warning.

Every run of the checker has two more options:

- `-ArequirePrefixInWarningSuppressions`: a `@SuppressWarnings` suppresses a
  checker warning only if it names the checker, as in
  `"pathtofile:method.invocation"`. The option changed no warning: no
  `@SuppressWarnings` that a library already has hides one.
- `-AwarnRedundantAnnotations`: the checker warns at an annotation that is the
  same as the default at its location. It reported 3 of the 163 qualifiers
  that had been written (2 in maven-resolver, 1 in spring-boot-loader). They
  were removed, and it reports none now.

No code was changed: each patch in `annotations/` adds only annotations (with
a receiver parameter where the annotation is on the receiver), their imports,
line breaks, and the suppressions with their comments. A script checked this
by comparing each changed file with the checked commit after removing those
things. The counts in the comments were checked by running the checker on
the annotated libraries without the 56 suppression lines: each library gave
the number of warnings that its comments give, 70 in all. Neither script is
kept.

## Summary

- 7 libraries, 363,197 lines of Java code checked (4,775 files), each at the
  last commit of its default branch on or before 2026-12-01, containing 119
  `Path.toFile()` call sites, 1 `Path` implementation and 1 `FileSystem`
  subclass.
- 110 warnings on the unannotated code.
- 160 qualifiers and 47 class-level defaults were written, in 76 files.
- 70 warnings remain:
  - 20 true positives;
  - 23 false positives of the PathToFile Checker;
  - 27 false positives of the Checker Framework, which any checker built on
    it gives on the same code: 21 `type.anno.before.modifier` warnings, about
    where JUnit and fabric-loader write `@Nullable`, and 6 failures or
    crashes of type argument inference.
- 56 `@SuppressWarnings` suppress the 70, each with a comment that says which
  kind it is and why. 26 more files have only suppressions.
- The checker did not crash on any library, and no file was left unchecked.
  Type argument inference crashed at 3 expressions; each is reported as a
  warning (`type.argument.inference.crashed`, among the 6 above), and the
  checker goes on.
- The 20 true positives are 5 distinct problems in 2 libraries (Liquibase and
  maven-resolver). 4 of the 5 were made to throw
  `UnsupportedOperationException` on the latest released jars; the other was
  confirmed by reading bytecode.
- 25 of the 110 unannotated warnings are `override.param` or `override.return`
  on a method that overrides a JDK method, all in spring-boot-loader. They say
  nothing about a `toFile()` call; they are the price of implementing `Path`,
  `FileSystem` or `FileSystemProvider`.
- The latest releases, checked first, gave the same 20 true positives and one
  false positive fewer (see "The latest releases").

## Subject programs

The AI assistant chose the libraries from Sourcegraph searches for
`Path.toFile()` call sites, non-default file systems and `Path`
implementations, ranked by GitHub stars, and from a list of 59 projects that
it compiled and cloned to look for the same things. Neither the search results
nor that list is kept. The seven fall into three groups.

Each subject is checked at one commit: the last commit of its default branch,
following first parents, whose commit date is on or before 2026-12-01 (UTC).
`setup.sh` fetches that exact commit and stops if a clone is at any other one.
For fabric-loader, Hutool and bundletool that commit is also the latest
release (0.20.1, 5.8.48 and 1.18.3).

| Group | Subject | Branch | Commit | Commit date | What it has |
|---|---|---|---|---|---|
| A: creates paths that are not on the default file system, and calls `toFile()` | JUnit | `main` | [`af88c19`](https://github.com/junit-team/junit-framework/tree/af88c19ae0cde983df760fcc84f4ea2ec45b9abb) | 2026-12-01 | scans jars through zip file systems |
| A | Liquibase | `main` | [`5e5d081`](https://github.com/liquibase/liquibase/tree/5e5d0811f06789a0d73b13e0ea14a9627e94375a) | 2026-12-01 | reads changelogs from zip files |
| A | maven-resolver | `master` | [`72d1756`](https://github.com/apache/maven-resolver/tree/72d17565ab270eceddbdcf5e7f8c54a865647ccc) | 2026-11-30 | local repository may be on any file system; its demo uses Jimfs |
| A | fabric-loader | `master` | [`cb9523b`](https://github.com/FabricMC/fabric-loader/tree/cb9523bc29ef775c50b6aef5e43bc56927cd8e67) | 2026-10-19 | mods are jars, opened as zip file systems |
| B: implements `Path` | spring-boot-loader | `main` | [`fc7904e`](https://github.com/spring-projects/spring-boot/tree/fc7904e3b3c977a2b9f132ef10202e5ebee8d004) | 2026-12-01 | `NestedPath` for nested jars |
| C: public API takes a `Path` and calls `toFile()` | Hutool | `v5-master` | [`87ec118`](https://github.com/chinabugotech/hutool/tree/87ec11862baae72914df703e25939eb44a8a843c) | 2026-10-09 | `PathUtil`, `FileUtil`, `WatchMonitor` |
| C | bundletool | `master` | [`586a43a`](https://github.com/google/bundletool/tree/586a43a450712a1067f3d92cf7574dee68226302) | 2025-12-15 | 42 `toFile()` calls, the most of the seven |

Only main source is checked. JUnit, maven-resolver and Hutool have several
modules; the modules are compiled together by one javac run, so that an
annotation in one module is seen by the others. `units.txt` lists the source
directories.

## How much there is to check

From `summary.csv`:

| Subject | Code lines | `toFile()` call sites | `Path` implementations | `FileSystem` subclasses | Declarations of type `Path` |
|---|---:|---:|---:|---:|---:|
| JUnit | 49,581 | 7 | 0 | 0 | 158 |
| Liquibase | 94,514 | 8 | 0 | 0 | 43 |
| maven-resolver | 46,134 | 29 | 0 | 0 | 352 |
| fabric-loader | 15,036 | 14 | 0 | 0 | 155 |
| spring-boot-loader | 6,771 | 7 | 1 | 1 | 84 |
| Hutool | 110,061 | 12 | 0 | 0 | 168 |
| bundletool | 41,100 | 42 | 0 | 0 | 344 |
| **Total** | **363,197** | **119** | **1** | **1** | **1,304** |

## Checker results

| Subject | Warnings, unannotated | Qualifiers written | Class-level defaults | Warnings that remain | True positives | False positives of the PathToFile Checker | False positives of the Checker Framework |
|---|---:|---:|---:|---:|---:|---:|---:|
| JUnit | 24 | 41 | 0 | 17 | 0 | 3 | 14 |
| Liquibase | 4 | 16 | 0 | 2 | 2 | 0 | 0 |
| maven-resolver | 8 | 26 | 47 | 21 | 18 | 2 | 1 |
| fabric-loader | 16 | 18 | 0 | 13 | 0 | 4 | 9 |
| spring-boot-loader | 33 | 44 | 0 | 3 | 0 | 3 | 0 |
| Hutool | 14 | 6 | 0 | 7 | 0 | 7 | 0 |
| bundletool | 11 | 9 | 0 | 7 | 0 | 4 | 3 |
| **Total** | **110** | **160** | **47** | **70** | **20** | **23** | **27** |

"Warnings that remain" are the warnings on the annotated library before the
suppressions were written; with the suppressions, `annotated.log` has none.
Line numbers below are those of the unannotated source at the checked commit.

- **The warning count can go up.** maven-resolver has 8 warnings unannotated
  and 21 annotated. Unannotated, every `Path` is `@ToFileSupported` by default,
  so the checker accepts every `toFile()` call and warns only where a path from
  another file system first appears. Once the annotations say which paths may
  be on another file system, the warnings move to the `toFile()` calls.
- **Time per checker run** (javac with the checker): 4 s for
  spring-boot-loader up to about 30 s for Liquibase. javac without the checker
  was not measured, so the overhead is unknown.
- **Kinds of the 110 unannotated warnings:** 53 about the flow of a path
  (`argument`, `return`, `assignment`), 25 `override.param` or
  `override.return` (all in spring-boot-loader: 18 in its `FileSystemProvider`
  subclass, 6 in its `Path` implementation, 1 in its `FileSystem` subclass),
  21 `type.anno.before.modifier`, 4 failures of type argument inference and 3
  crashes of it, 3 `method.invocation` on a `toFile()` call, 1
  `tofile.implementation.inherited`.
- **No checker crash.** No log has "The Checker Framework crashed", a stack
  trace or a compile error, so every file was checked to its end. `run.sh`
  prints the number of crashes for each run.

### True positives (20 warnings, 5 problems)

"Reproduced" means that `repro/run.sh` runs the latest released jar (Liquibase
5.0.4, maven-resolver 2.0.26) and the call throws
`UnsupportedOperationException` at the line given. Each file with a true
positive is the same in that release as at the checked commit, except
`WagonTransporter.java`, which has changed since but still makes both calls.
Whether the projects already know about these problems was not checked.

#### Liquibase (2 warnings, 1 problem)

1. **`PathResource.openOutputStream` on a resource inside a zip file.**
   `PathResource.java:67` and `:68` call `parent.toFile()` to create the parent
   directory. A `PathResource` that `ZipResourceAccessor` created has a path in
   a zip file system. Reproduced:
   `new ZipResourceAccessor(zip).get("db/changelog.xml").resolveSibling("out/new.sql").openOutputStream(new OpenOptions())`
   throws at `PathResource.java:67`. Line 68 is the same call one line later.

#### maven-resolver (18 warnings, 4 problems)

maven-resolver supports a local repository on a file system other than the
default one: its demo `Booter.java` creates the local repository with
`Jimfs.newFileSystem`, and `ConfigurationProperties` and `DefaultInstaller`
mention Jimfs. So every path in the local repository is
`@MaybeToFileSupported`.

2. **`WagonTransporter` (2 warnings).** `WagonTransporter.java:438` (download)
   and `:497` (upload) call `dataPath.toFile()` on the task's data path, which
   the connector places in the local repository. Reproduced with the Wagon file
   transport and a data path on Jimfs; in release 2.0.26 the two lines are
   `:424` and `:471`. The file, JDK and Apache transports do not call
   `toFile()`.
3. **`MergeableMetadata.merge(Path, Path)` (2 warnings, one line).**
   `MergeableMetadata.java:53` is the default method
   `merge(current.toFile(), result.toFile())`. `DefaultInstaller` and
   `DefaultDeployer` call it with a path in the local repository, so any
   implementation that only overrides the deprecated `merge(File, File)`
   throws. Reproduced.
4. **Deprecated accessors that return a `File` (13 warnings).** Each is
   `return path != null ? path.toFile() : null`:
   `LocalRepository.java:133`, `RepositoryEvent.java:252`,
   `DefaultArtifact.java:338`, `SubArtifact.java:194`,
   `DefaultMetadata.java:233`, `LocalArtifactResult.java:69`,
   `LocalMetadataResult.java:65`, `TransferResource.java:193`,
   `ArtifactTransfer.java:74`, `MetadataTransfer.java:74`, `GetTask.java:112`,
   `PutTask.java:89`, `UpdateCheck.java:116`. Reproduced for
   `LocalRepository.getBasedir()` and `DefaultArtifact.getFile()`; the other 11
   are the same line. These methods are deprecated in favor of the `Path`
   accessors, and their documentation does not say that they throw. A client
   reaches them only if it uses another file system and still calls a
   deprecated method. Without these 13, the true positives are 7 warnings and
   4 problems.
5. **`SigstoreSignatureArtifactGenerator` (1 warning), not reproduced.**
   `SigstoreSignatureArtifactGenerator.java:126` passes `artifact.getPath()` to
   `KeylessSigner.signFile(Path)` of sigstore-java 2.4.0. The bytecode of
   `KeylessSigner.signFiles` calls `Path.toFile()` on it. It was not run,
   because signing needs the Sigstore service. The checker found this without
   any annotation of sigstore-java, because an unannotated `Path` parameter is
   `@ToFileSupported`.

### False positives of the PathToFile Checker (23)

| Cause | Warnings | Where |
|---|---:|---|
| A `Path` or `FileSystem` implementation must repeat the JDK's `@PolyToFileSupported` signatures, but its paths are never on the default file system | 2 | spring-boot-loader 2 |
| The scheme of a URI or URL is not tracked | 12 | Hutool 6, fabric-loader 2, bundletool 2, spring-boot-loader 1, JUnit 1 |
| The qualifier leaks into generic code that has nothing to do with paths | 1 | Hutool 1 |
| The exception is caught | 2 | JUnit 2 |
| Other | 6 | maven-resolver 2, bundletool 2, fabric-loader 2 |

**Implementation of `Path` and `FileSystem` (2).** spring-boot-loader
`NestedPath.java:56` and `NestedFileSystem.java:170`. The annotated JDK
declares
`@PolyToFileSupported FileSystem getFileSystem(@PolyToFileSupported Path this)`
and
`@PolyToFileSupported Path getPath(@PolyToFileSupported FileSystem this, ...)`.
`NestedPath.getFileSystem()` returns a field, which cannot be polymorphic, so
the override gets an `override.return` warning. `NestedFileSystem.getPath`
returns `new NestedPath(...)`, whose constructor is `@MaybeToFileSupported`,
so it gets a `return` warning. No `NestedPath` is ever on the default file
system, so no caller can observe a wrong result.

**URI scheme (12).** `Paths.get(URI)` returns `@MaybeToFileSupported`, because
a `jar:` URI gives a path in a zip file system. In these places the URI has the
`file` scheme or the path is never passed to `toFile()`:

- Hutool `WatchMonitor.java:117`, `:199`, `:211` and `WatchUtil.java:63`,
  `:179`, `:301`: the path is registered with the default file system's
  `WatchService`. A path of another file system fails there with
  `ProviderMismatchException`, and `toFile()` is not called on it.
- fabric-loader `UrlUtil.java:47`, `:59`: the URL is a code source, and the
  `jar:` case is handled before.
- bundletool `SdkToolsLocator.java:98` (2 warnings): the branch is taken only
  when the URL's protocol is not `jar`.
- spring-boot-loader `Archive.java:102`: the code source of the launcher class.
- JUnit `ClasspathRootSelector.java:117`: the path goes to
  `selectClasspathRoots`, which only converts it back to a URI. The warning's
  key is `type.arguments.not.inferred`, but its message is the constraint
  `@MaybeToFileSupported Path <: @ToFileSupported Path` for `Set.of(path)`,
  and the Tainting Checker does not report this line.

**Generic code (1).** Hutool `ObjectUtil.java:574`. A generic method whose type
parameter has nothing to do with paths gets a warning, because the strict
supertypes of `Path` and `FileSystem` (`Object`, `Comparable`,
`AutoCloseable`, ...) are relevant types too.

**Caught (2).** JUnit `UriSource.java:63`, `:66`: the calls are in a `try`
whose `catch (RuntimeException)` falls back to another representation.

**Other (6).**

- maven-resolver `WagonTransporter.java:447`, `:508`: `tempFile.getPath()` is a
  file that `Files.createTempFile` made, or one next to a `File`. The interface
  `PathProcessor.TempFile` cannot say so, because it also wraps temporary files
  next to a local repository path.
- bundletool `SdkToolsLocator.java:220`, `:247`: the paths come from a
  `FileSystem` field that is the default file system except in tests, which
  inject another one.
- fabric-loader `ModContainerImpl.java:134`: a `List<Path>` is returned as a
  `List<@MaybeToFileSupported Path>`; generics are invariant.
- fabric-loader `RuntimeModRemapper.java:171`: a path in a zip file system is
  passed to tiny-remapper, which is not annotated. Whether tiny-remapper calls
  `toFile()` on it was not examined.

### False positives of the Checker Framework (27)

These do not depend on the PathToFile Checker. The Tainting Checker, built
from the same commit, was run on the unannotated JUnit, maven-resolver and
bundletool for comparison; its results are not kept.

| Cause | Warnings | Where |
|---|---:|---|
| `type.anno.before.modifier`: a style warning | 21 | JUnit 12, fabric-loader 9 |
| Type argument inference fails or crashes, at the same place with the Tainting Checker | 4 | JUnit 2, bundletool 2 |
| Type argument inference does not resolve the polymorphic qualifier of a method reference | 2 | maven-resolver 1, bundletool 1 |

**Style (21).** The framework asks for `private @Nullable String gameId`
where the source writes `@Nullable` before `private`. It issues this warning
for every checker (the Tainting Checker reports the same 12 in JUnit), and no
`Path` is involved. They are 12 fields in 10 classes of JUnit and 5 fields
and 4 methods of fabric-loader's `MappingConfiguration`.

**Type argument inference, same place (4).** The Tainting Checker reports the
same warning at the same line:

- JUnit `CollectionUtils.java:189`, `type.arguments.not.inferred`;
- JUnit `SuiteAnnotationSupport.java:32`, bundletool `ApkMatcher.java:338` and
  `VariantMatcher.java:141`, `type.argument.inference.crashed`: "False bound
  for: Constraint: ? extends @MaybeToFileSupported ...". The checker reports
  the crash as this warning and goes on with the rest of the file.

**Method reference to a polymorphic method (2).** maven-resolver
`NodeListGenerator.java:163` (`.map(Path::toAbsolutePath).map(Path::toString)`)
and bundletool `FileUtils.java:57`
(`.map(Path::getParent).distinct().collect(toImmutableList())`). The annotated
JDK declares `@PolyToFileSupported Path getParent(@PolyToFileSupported Path this)`.
For the method reference, inference leaves `@PolyToFileSupported` in the
stream's element type instead of replacing it by the receiver's qualifier, and
the next call fails with `@PolyToFileSupported Path <: @ToFileSupported Path`.
The Tainting Checker does not report these two lines, because the JDK has no
`@PolyTainted` there, but it does the same on this class: it reports
`methodref.receiver` in `f` and `type.arguments.not.inferred` ("@PolyTainted P
<: @Untainted P") in `g`, and nothing in `h`, where a lambda replaces the
method reference.

```java
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;
import org.checkerframework.checker.tainting.qual.PolyTainted;
import org.checkerframework.checker.tainting.qual.Untainted;

class P {
  @PolyTainted P parent(@PolyTainted P this) {
    return this;
  }

  String name(@Untainted P this) {
    return "";
  }
}

class T {
  static String f(List<@Untainted P> ps) {
    return ps.stream().map(P::parent).map(P::name).collect(Collectors.joining(":"));
  }

  static List<@Untainted P> g(Collection<@Untainted P> ps) {
    return ps.stream().map(P::parent).distinct().collect(Collectors.toList());
  }

  static List<@Untainted P> h(Collection<@Untainted P> ps) {
    return ps.stream().map(p -> p.parent()).distinct().collect(Collectors.toList());
  }
}
```

### A problem that is not about `toFile()`

This was noticed while writing the Liquibase reproduction. It was run once on
the released jar; `repro/run.sh` does not include it.

`ResourceAccessor.NotFoundResource.openOutputStream` calls itself
(`ResourceAccessor.java:356`): `return openOutputStream(new OpenOptions())`.
For a resource that does not exist,
`new ZipResourceAccessor(zip).get("out/new.sql").openOutputStream(new OpenOptions())`
throws `StackOverflowError`.

## How hard it was

- **Most annotations are in maven-resolver.** It has 73 of the 207 annotations
  (26 qualifiers and 47 class-level defaults). The other six libraries needed
  6 to 44 qualifiers each.
- **Overrides of JDK methods.** A subclass of `FileSystemProvider` must write
  `@MaybeToFileSupported` on each `Path` parameter of each method that it
  overrides, and an implementation of `Path` must write `@PolyToFileSupported`
  on the methods that return a path and on their receivers. 25 of
  spring-boot-loader's 33 unannotated warnings ask for such an annotation.
  They carry no information: the overridden method already has the
  annotation.
- **Cascades.** In code that handles paths of any file system, one
  `@MaybeToFileSupported` field forces the same annotation on every method
  that the path flows through. `List<Path>` and other generic types make this
  worse, because `List<@MaybeToFileSupported Path>` and `List<Path>` are
  unrelated types.
- **Class-level defaults.** For maven-resolver, annotating each declaration
  was abandoned after 22 annotations had turned 8 warnings into 42. Instead,
  each class that handles local repository paths got
  `@DefaultQualifier(MaybeToFileSupported.class)`, which makes every
  unannotated `Path` in the class `@MaybeToFileSupported`. A script added it to
  each class that a warning pointed to and repeated until no warning was left
  that an annotation could remove: 5 rounds, 47 classes. Removing each one in
  turn and rerunning the checker brought a warning back every time, so all 47
  are needed. Neither script is kept. One class, `BasicRepositoryConnector`,
  has 6 explicit qualifiers instead, because the default also applies to the
  lower bounds of the class's type parameters.
- **Compile problems.** All seven libraries compile with javac 25 and the
  checker, after these workarounds, all in `units.txt`: Lombok as an extra
  annotation processor and the released jar for a generated parser
  (Liquibase); `--release 8` (Hutool); the released jar for generated or shaded
  classes and one excluded file (bundletool, JUnit); two more excluded files
  whose sealed hierarchy spans packages (JUnit). maven-resolver's commit has
  an unreleased version, so Maven resolves its modules' classpaths in one
  reactor run, and its second unit reads the classes of the first from source.
- **Time.** The annotation was not timed. No human effort was measured.

What needed thought:

1. **Whether a path can be on another file system.** For maven-resolver this
   was decided by the project's own Jimfs demo. For bundletool's
   `SdkToolsLocator` the answer is "only in tests", and the warnings stayed.
2. **Which constructor annotation to use for a `Path` implementation.**
   `NestedPath` inherits `Path.toFile()`, which throws for every `NestedPath`,
   so its constructor is `@MaybeToFileSupported`. An earlier version of the
   checker (commit `fa34b4f45b`) accepted a `@PolyToFileSupported` constructor,
   which left one warning fewer; the current version reports
   `tofile.implementation.inherited` for it.

## Observations about the checker

These came up during the run. None was changed in the checker.

1. **Overrides should inherit the JDK's parameter annotations.** 25 of the 110
   unannotated warnings would not exist.
2. **There is no way to say that every instance of a class is
   `@MaybeToFileSupported`.** A `NestedPath` parameter is `@ToFileSupported` by
   default although no such object exists, and its `getFileSystem()` override
   and the `getPath` method that creates it each leave a false positive.
3. **Strict supertypes of `FileSystem` default to `@ToFileSupported`.**
   Casting an `Object` to `AutoCloseable` gives a `@MaybeToFileSupported
   AutoCloseable`, which a method with an unannotated `AutoCloseable` parameter
   then rejects. Hutool's `NioUtil.close(AutoCloseable)` needed a
   `@MaybeToFileSupported` annotation for this reason alone, JUnit's
   `CloseablePath` needed one on the `Closeable` field and constructor
   parameter that hold a zip file system, and the "generic code" false
   positive has the same origin.
4. **Type argument inference** crashes in bundletool and JUnit and does not
   resolve polymorphic qualifiers of method references (see "False positives
   of the Checker Framework").
5. **`@DefaultQualifier(MaybeToFileSupported.class)` on a class** is the only
   practical way to annotate code that is written for any file system. The
   manual does not mention it, nor its effect on the lower bounds of the
   class's type parameters.
6. **`CheckerMain` ignores `-cp` on the command line** when an `@argfile`
   contains the text `-cp` or `-classpath` anywhere, here in the file name
   `maven-resolver-transport-classpath`. `run.sh` puts the class path inside
   the argument file to avoid this.
7. **A rule for `"file".equals(uri.getScheme())` was tried and not adopted.**
   With it, `Path.of(uri)` is `@ToFileSupported` after such a test. Tried on
   the latest releases, it removed 1 of their 105 unannotated warnings (Liquibase
   `ClassLoaderResourceAccessor.java:151`), because the libraries rarely test
   the scheme before `Paths.get(uri)`. It needs `URI` to be a relevant type and
   about 180 lines in the checker. The results in this directory do not use
   it.

## The latest releases

The same procedure was first run on each subject's latest release, without
the two options above and without suppressions. Counted as above, that run
gave 105 warnings on the unannotated code, 160 qualifiers, 47 class-level
defaults, and 69 remaining warnings: 20 true positives and 49 false
positives. Its 160 qualifiers include the 3 redundant ones, which
maven-resolver and spring-boot-loader still had then. Its results are not in
this directory. fabric-loader, Hutool and bundletool are at the same commit
in both runs.

| Subject | Release | Release date | At the release, compared with the checked commit |
|---|---|---|---|
| JUnit | `r6.1.3` | 2026-08-07 | 19 unannotated warnings, 38 qualifiers, 16 false positives. Since then `CloseablePath` was rewritten (5 more unannotated warnings, 3 more qualifiers) and the new class `SuiteAnnotationSupport` has the inference crash. |
| Liquibase | `v5.0.4` | 2026-08-20 | The same warnings at the same lines, and the same annotations. |
| maven-resolver | `maven-resolver-2.0.26` | 2026-11-22 | The same warnings and annotations. The four in `WagonTransporter.java` are at `:424`, `:433`, `:471` and `:482`. |
| spring-boot-loader | `v4.2.0` | 2026-11-19 | The same warnings at the same lines, and the same annotations. |

## Limitations of this run

- **Only main source, and only the listed modules.** Tests and the other
  modules of JUnit, Liquibase and spring-boot were not checked.
- **True positives are about supported uses, as judged from the libraries'
  documentation and demos.** maven-resolver's 13 deprecated accessors are the
  weakest case; see problem 4.
- **Public methods that take a `Path` and call `toFile()` are not reported.**
  No `toFile()` call site of Hutool (12) or bundletool (42) gets a
  `method.invocation` warning. An unannotated `Path` parameter is
  `@ToFileSupported`, so the checker treats the requirement as part of the
  method's contract and would warn in a client that passes another path.
  Whether each library documents that requirement was not examined.
- **Annotated sources were not built by the subjects' own builds.** That would
  need `checker-qual` as a dependency of each subject.

## Files

`README.md` lists the files in this directory and how to rerun everything.
