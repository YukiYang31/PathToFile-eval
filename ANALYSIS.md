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
3. **Annotate the paths that clients supply.** An unannotated `Path` is
   `@ToFileSupported`, so steps 1 and 2 never reach a method that takes a
   `Path` from its caller and calls `toFile()` on it: the checker accepts the
   call and would warn only in a client, and no client is checked here. So
   each of the 120 uses of `toFile()` was traced back to where its path comes
   from, whether or not it had a warning. The path is a **client path** if it
   is, is resolved against, or is an element of
   - a parameter of a public or protected method or constructor of a public
     class (a setter of a public builder counts), or
   - the return value of a method that the client implements (JUnit's
     `TempDirFactory.createTempDirectory`).

   Such a parameter or return type is annotated `@MaybeToFileSupported`,
   unless its documentation restricts the path to the default file system
   (none does), the library marks the class as internal (JUnit's
   `@API(status = INTERNAL)`, fabric-loader's `impl` packages), or a client
   cannot call the method (the class has no public constructor or factory,
   as bundletool's `D8DexMerger`). A path that the library makes itself (a
   temporary file, `Paths.get(String)`, `File.toPath()`, a code source) is
   not a client path.
4. Follow the warnings that the new annotations cause, and annotate again,
   until no true annotation removes a warning.
5. Do not annotate a `Path` as `@MaybeToFileSupported` only because it comes
   from `Paths.get(URI)` when the surrounding code or documentation shows that
   the URI has the `file` scheme. The warning stays and is a false positive.
6. Classify each warning that stays:
   - **true positive**: the `toFile()` call that the warning is about can throw
     `UnsupportedOperationException` in a use that the library supports or
     that its public API allows, and the exception is not caught, or is caught
     only for the operation to fail with another exception;
   - **false positive of the Checker Framework**: the framework, on which the
     checker is built, gives the same warning with another checker. Either the
     Tainting Checker reports it at the same place, or the warning does not
     depend on the checker (`type.anno.before.modifier`), or the Tainting
     Checker reports it on a small class with the same code pattern;
   - **false positive of the PathToFile Checker**: any other warning.
7. Suppress each warning that stays with a `@SuppressWarnings` on the
   enclosing method, commented `// true positive: ...`,
   `// false positive: ...` (the PathToFile Checker's) or
   `// false positive (Checker Framework): ...` (in
   `annotations/<subject>.patch`, with the annotations). A suppression covers
   one warning, or the number that its comment gives, as in
   `// true positive (2 warnings): ...`, when it covers several with the same
   classification. Two kinds of warning have their suppression elsewhere:
   - where one method has a true positive and a false positive (the two `run`
     methods in maven-resolver's `WagonTransporter.java`, `extractAapt2` in
     bundletool's `SdkToolsLocator.java`), the false positive's is on the
     local variable declaration;
   - for `type.anno.before.modifier`, which is about a field or method
     declaration, it is on the enclosing class (or on the enclosing method,
     for a field of an anonymous class). On the declaration itself, a
     `@SuppressWarnings` changes the order of the annotations that the
     warning is about.
8. Run the checker on the annotated library with `-AwarnUnneededSuppressions`.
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
line breaks, and the suppressions with their comments. There are two
exceptions, both in JUnit's `TempDirDeletionStrategy.java`: one
`new SimpleFileVisitor<>()` became
`new SimpleFileVisitor<@MaybeToFileSupported Path>()`, because the
annotation needs the type argument to be written, and one existing
`@SuppressWarnings` got the checker's key as a second value. A script checked
this by comparing each changed file with the checked commit after removing
those things. The counts in the comments were checked by running the checker
on the annotated libraries without the 107 suppressions: each library gave
the number of warnings that its comments give, 128 in all. Neither script is
kept.

## Summary

- 7 libraries, 363,197 lines of Java code checked (4,775 files), each at the
  last commit of its default branch on or before 2026-12-01, containing 120
  uses of `Path.toFile()` (119 calls and 1 method reference), 1 `Path`
  implementation and 1 `FileSystem` subclass.
- 110 warnings on the unannotated code.
- 340 qualifiers and 47 class-level defaults were written, in 120 files. 180
  of the qualifiers were written for client paths (step 3 and what follows
  from it).
- 128 warnings remain:
  - 70 true positives: 20 where the library itself makes, or documents that
    it supports, a path of another file system, and 50 where a client path
    reaches `toFile()`;
  - 31 false positives of the PathToFile Checker;
  - 27 false positives of the Checker Framework, which any checker built on
    it gives on the same code: 21 `type.anno.before.modifier` warnings, about
    where JUnit and fabric-loader write `@Nullable`, and 6 failures or
    crashes of type argument inference.
- 107 `@SuppressWarnings` suppress the 128, each with a comment that says
  which kind it is and why. 28 more files have only suppressions.
- 76 of the 120 uses of `toFile()` have a warning (69 true positives, 7
  false positives; the other true positive is a path passed to a library that
  calls `toFile()`). Of the other 44, the checker proves 1 safe from a test of
  the path's file system (JUnit), and 43 are on paths that the library makes
  itself or that only internal API can supply.
- The checker did not crash on any library, and no file was left unchecked.
  Type argument inference crashed at 3 expressions; each is reported as a
  warning (`type.argument.inference.crashed`, among the 6 above), and the
  checker goes on.
- The first 20 true positives are 5 distinct problems in 2 libraries
  (Liquibase and maven-resolver).
- The 50 true positives on client paths are in 5 libraries (bundletool 36,
  Hutool 6, maven-resolver 6, Liquibase 1, spring-boot-loader 1). None of the
  methods documents that its path must be on the default file system.
- 62 of the 70 true positives were made to throw
  `UnsupportedOperationException` on the latest released jars, through public
  API only: 19 of the first 20 and 43 of the 50. The other 8 cannot throw on
  their own: each is a second `toFile()` call on a path of the same file
  system as an earlier call, and the earlier call throws first (see
  "Reproduction").
- 25 of the 110 unannotated warnings are `override.param` or `override.return`
  on a method that overrides a JDK method, all in spring-boot-loader. They say
  nothing about a `toFile()` call; they are the price of implementing `Path`,
  `FileSystem` or `FileSystemProvider`.
- The latest releases, checked first and without step 3, gave the same first
  20 true positives (see "The latest releases").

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

| Subject | Code lines | Uses of `toFile()` | `Path` implementations | `FileSystem` subclasses | Declarations of type `Path` |
|---|---:|---:|---:|---:|---:|
| JUnit | 49,581 | 7 | 0 | 0 | 158 |
| Liquibase | 94,514 | 8 | 0 | 0 | 43 |
| maven-resolver | 46,134 | 29 | 0 | 0 | 352 |
| fabric-loader | 15,036 | 14 | 0 | 0 | 155 |
| spring-boot-loader | 6,771 | 7 | 1 | 1 | 84 |
| Hutool | 110,061 | 12 | 0 | 0 | 168 |
| bundletool | 41,100 | 43 | 0 | 0 | 344 |
| **Total** | **363,197** | **120** | **1** | **1** | **1,304** |

A use of `toFile()` is a call or a method reference. The only method
reference is `Path::toFile` in bundletool's `DdmlibDevice.java:178`.

## Checker results

| Subject | Warnings, unannotated | Qualifiers written | Class-level defaults | Warnings that remain | True positives | False positives of the PathToFile Checker | False positives of the Checker Framework |
|---|---:|---:|---:|---:|---:|---:|---:|
| JUnit | 24 | 78 | 0 | 19 | 0 | 5 | 14 |
| Liquibase | 4 | 17 | 0 | 3 | 3 | 0 | 0 |
| maven-resolver | 8 | 31 | 47 | 27 | 24 | 2 | 1 |
| fabric-loader | 16 | 18 | 0 | 13 | 0 | 4 | 9 |
| spring-boot-loader | 33 | 54 | 0 | 4 | 1 | 3 | 0 |
| Hutool | 14 | 28 | 0 | 13 | 6 | 7 | 0 |
| bundletool | 11 | 114 | 0 | 49 | 36 | 10 | 3 |
| **Total** | **110** | **340** | **47** | **128** | **70** | **31** | **27** |

Without step 3 of the procedure (client paths), the same run gave 160
qualifiers and 70 remaining warnings: 20 true positives, 23 false positives of
the PathToFile Checker and 27 of the Checker Framework. Step 3 added 180
qualifiers, 50 true positives and 9 false positives, and removed 1 false
positive.

"Warnings that remain" are the warnings on the annotated library before the
suppressions were written; with the suppressions, `annotated.log` has none.
Line numbers below are those of the unannotated source at the checked commit.

- **The warning count can go up.** maven-resolver has 8 warnings unannotated
  and 27 annotated. Unannotated, every `Path` is `@ToFileSupported` by default,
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

### True positives (70 warnings)

They are in two groups. In the first 20, the library itself makes a path of
another file system, or documents that it supports one. In the other 50, a
client path (step 3 of the procedure) reaches `toFile()`.

### Reproduction

"Reproduced" means that `repro/run.sh` runs the latest released jar (Liquibase
5.0.4, maven-resolver 2.0.26, spring-boot-loader 4.2.0, hutool-core 5.8.48,
bundletool 1.18.3), calls only public API with a path inside a zip file or in
an in-memory file system, and the `toFile()` call throws
`UnsupportedOperationException` at the line given. Each file with a true
positive of the first group is the same in that release as at the checked
commit, except `WagonTransporter.java`, which has changed since but still
makes both calls. The reproduced lines of the second group have the same
numbers in the release. Whether the projects already know about these
problems was not checked.

| Library | True positives | Reproduced | Not reproduced |
|---|---:|---:|---:|
| Liquibase | 3 | 2 | 1 |
| maven-resolver | 24 | 19 | 5 |
| spring-boot-loader | 1 | 1 | 0 |
| Hutool | 6 | 6 | 0 |
| bundletool | 36 | 34 | 2 |
| **Total** | **70** | **62** | **8** |

The 8 that were not reproduced have one reason: the call is not the first
`toFile()` call on its path. An earlier call, on the same path or on a path
that the public API derives from the same path, throws first, so no input
makes the later call the one that throws. Each is still a call that a fix has
to change.

| Not reproduced | The call that throws first | Why the first call cannot be passed |
|---|---|---|
| Liquibase `PathResource.java:68` | `PathResource.java:67` | Both are `parent.toFile()`, one line apart. |
| maven-resolver `IpcClient.java:225`, `:248` | `IpcClient.java:162` | All three are on the lock file or its directory. |
| maven-resolver `IpcClient.java:222`, `:245`, `:269` | `IpcClient.java:162` | These are on the log file. The only public way to make an `IpcClient` is `new IpcNamedLockFactory(Path ipcHome)`, which resolves the lock directory and the log directory against the same `ipcHome`, so they are on the same file system. |
| bundletool `ResultUtils.java:65` | `ResultUtils.java:119` | `readTableOfContents` calls `ensureSingleToc` on the same path before it reads the archive. |
| bundletool `ExtractApksCommand.java:302` | `ResultUtils.java:119` | `execute()` calls `ResultUtils.readTableOfContents` on the archive path before it extracts from it. |

Three reproductions need more than a path inside a zip file:

- **Hutool `PathUtil.java:768`** is in the handler of an
  `AccessDeniedException` from `Files.delete`. The zip file system never
  throws one. The reproduction uses an in-memory file system that has POSIX
  permissions (`com.github.marschall:memoryfilesystem`) and deletes a file in
  a directory that is not writable.
- **bundletool `SdkToolsLocator.java:122`** is reached only when the jar
  contains an aapt2 binary. The jar on Maven Central does not; the jar of the
  same release on GitHub (`bundletool-all-1.18.3.jar`) does, and `repro/run.sh`
  downloads it for this one case.
- **maven-resolver `SigstoreSignatureArtifactGenerator.java:126`** builds a
  Sigstore signer first, which downloads the public Sigstore trust root (into
  `~/.sigstore-java`). The `toFile()` call inside sigstore-java comes before
  anything is signed, so no identity is needed and nothing is published.

Five bundletool reproductions need a valid input on the default file system
before the call is reached (an app bundle, an SDK bundle or an SDK archive);
`repro/bundletool/Repro.java` builds minimal ones with bundletool's own
commands. `DdmlibDevice` is given a fake device (a `java.lang.reflect.Proxy`
of ddmlib's `IDevice`) on which every shell command succeeds.

### True positives where the library supports another file system (20 warnings, 5 problems)

#### Liquibase (2 warnings, 1 problem)

1. **`PathResource.openOutputStream` on a resource inside a zip file.**
   `PathResource.java:67` and `:68` call `parent.toFile()` to create the parent
   directory. A `PathResource` that `ZipResourceAccessor` created has a path in
   a zip file system. Reproduced:
   `new ZipResourceAccessor(zip).get("db/changelog.xml").resolveSibling("out/new.sql").openOutputStream(new OpenOptions())`
   throws at `PathResource.java:67`. Line 68 is the same call one line later
   and is never reached with such a path.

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
   throws. Both calls reproduced: the second one with only the second path in
   the local repository.
4. **Deprecated accessors that return a `File` (13 warnings).** Each is
   `return path != null ? path.toFile() : null`:
   `LocalRepository.java:133`, `RepositoryEvent.java:252`,
   `DefaultArtifact.java:338`, `SubArtifact.java:194`,
   `DefaultMetadata.java:233`, `LocalArtifactResult.java:69`,
   `LocalMetadataResult.java:65`, `TransferResource.java:193`,
   `ArtifactTransfer.java:74`, `MetadataTransfer.java:74`, `GetTask.java:112`,
   `PutTask.java:89`, `UpdateCheck.java:116`. All 13 reproduced. These
   methods are deprecated in favor of the `Path`
   accessors, and their documentation does not say that they throw. A client
   reaches them only if it uses another file system and still calls a
   deprecated method. Without these 13, the true positives are 7 warnings and
   4 problems.
5. **`SigstoreSignatureArtifactGenerator` (1 warning).**
   `SigstoreSignatureArtifactGenerator.java:126` passes `artifact.getPath()` to
   `KeylessSigner.signFile(Path)` of sigstore-java 2.4.0, and
   `KeylessSigner.signFiles` calls `Path.toFile()` on it
   (`KeylessSigner.java:659`) before it signs. Reproduced with
   `SigstoreSignatureArtifactGeneratorFactory` and an artifact whose file is
   on Jimfs. The checker found this without any annotation of sigstore-java,
   because an unannotated `Path` parameter is `@ToFileSupported`.

### True positives on client paths (50 warnings)

Each of these methods takes a `Path` from its caller, directly or through a
builder, and calls `toFile()` on it, on a path resolved against it, or on an
element of it. Nothing in the method's documentation, or elsewhere in its
file, says that the path must be on the default file system. A client that
passes a path inside a zip file or on an in-memory file system gets an
`UnsupportedOperationException` from inside the library. Unannotated, the
checker accepts all of these calls, because an unannotated parameter is
`@ToFileSupported`.

These are weaker than the first 20: no library says that it supports such a
path here, and a reader may hold that a method that needs a `File` implicitly
requires the default file system. They are counted as true positives because
the public signature accepts any `Path`, a caller cannot tell from the
signature or the documentation that the method will call `toFile()`, and the
failure is an undocumented unchecked exception. The first 20 do not depend on
that judgment.

| Library | Warnings | Entry point (public unless noted) | `toFile()` at | Reproduced |
|---|---:|---|---|---|
| Liquibase | 1 | `FileSystemResourceAccessor.addRootPath(Path)` (protected; the class is deprecated) | `FileSystemResourceAccessor.java:41` | 1 |
| maven-resolver | 6 | `IpcNamedLockFactory(Path)` | `IpcClient.java:162`, `:222`, `:225`, `:245`, `:248`, `:269` | 1 (`:162`) |
| spring-boot-loader | 1 | `ZipContent.open(Path)`, `open(Path, String)` | `FileDataBlock.java:212` | 1 |
| Hutool | 6 | `Img.from(Path)`; `new FileResource(Path)`; `FileUtil.createRandomAccessFile(Path, FileMode)`; `PathUtil.loopFiles(Path, ...)` (2 warnings); `PathUtil.del(Path)` and the protected `delFile(Path)` | `Img.java:62`; `FileResource.java:43`; `FileUtil.java:3647`; `PathUtil.java:87`, `:98`; `PathUtil.java:768` | 6 |
| bundletool | 21 | Setters of the public command builders (see below) | see below | 20 |
| bundletool | 15 | Other public methods (see below) | see below | 14 |
| **Total** | **50** | | | **43** |

Notes on single cases:

- **maven-resolver `IpcClient`.** The six calls are in `createClient()`, on
  paths resolved against the constructor's parameter; the first one throws,
  so the other five are never reached (see "Reproduction").
  `IpcClient.newContext` catches the exception and throws a
  `RuntimeException` ("Unable to create new sync context") that has it as a
  suppressed exception, so the lock cannot be taken. Reproduced with a path on
  Jimfs.
- **spring-boot-loader `FileDataBlock`.** The call is reached only when the
  reading thread is interrupted, after which the class reads with a
  `RandomAccessFile`. Reproduced with a zip file inside a zip file and
  `Thread.currentThread().interrupt()` before a read.
- **Hutool `PathUtil.java:768`.** The call is in the handler of an
  `AccessDeniedException` from `Files.delete`.
- **Hutool `PathUtil.loopFiles`** returns a `List<File>`, so it cannot work
  for another file system; it could reject such a path with a message.

bundletool, setters of command builders (21 warnings). Each command is an
AutoValue class with a public builder; `execute()` or a method that it calls
opens the path with `new ZipFile(path.toFile())` or reads it with Guava's
`Files.asByteSource(path.toFile())`:

| Command | Setter | `toFile()` at |
|---|---|---|
| `AddTransparencyCommand` | `setBundlePath` | `AddTransparencyCommand.java:255` |
| `BuildApksCommand` | `setBundlePath`; `setRuntimeEnabledSdkArchivePaths`; `setRuntimeEnabledSdkBundlePaths` | `BuildApksCommand.java:956`; `:1080`; `:1182` |
| `BuildBundleCommand` | `addMetadataFile`, `setMainDexListFile`; `setModulesPaths` | `BuildBundleCommand.java:154`; `:208` |
| `BuildSdkApksCommand` | `setSdkBundlePath`; `setSdkArchivePath` | `BuildSdkApksCommand.java:311`; `:339` |
| `BuildSdkApksForAppCommand` | `setSdkBundlePath`; `setSdkArchivePath` | `BuildSdkApksForAppCommand.java:414`; `:442` |
| `BuildSdkAsarCommand` | `setSdkBundlePath` | `BuildSdkAsarCommand.java:114` |
| `BuildSdkBundleCommand` | `addMetadataFile`; `setModulesPaths`; `setSdkInterfaceDescriptors` | `BuildSdkBundleCommand.java:165`; `:198`; `:245` |
| `DumpCommand` | `setBundlePath` | `DumpManager.java:66`, `:81`, `:92` |
| `DumpSdkBundleCommand` | `setBundlePath` | `DumpSdkBundleManager.java:66` |
| `ExtractApksCommand` | `setApksArchivePath` | `ExtractApksCommand.java:302` (not reproduced) |
| `ValidateBundleCommand` | `setBundlePath` | `ValidateBundleCommand.java:75` |
| `CheckTransparencyCommand` | `setBundlePath` | `BundleModeTransparencyChecker.java:30` |

bundletool, other public methods (15 warnings):

| Method | `toFile()` at |
|---|---|
| `DumpManagerUtils.extractAndParseFromSdkBundle`, `extractAndParseFromAppBundle` | `DumpManagerUtils.java:144`, `:160` |
| `Device.installApks`, `push`, `syncPackageToDevice`, as `DdmlibDevice` implements them | `DdmlibDevice.java:178` (the method reference), `:290`, `:300` |
| `SdkAsar.buildFromZip` | `SdkAsar.java:68` |
| `ApkSizeUtils.getCompressedSizeByApkPaths`, `getVariantCompressedSizeByApkPaths` | `ApkSizeUtils.java:54` |
| `BundleParser.getModulesZip` | `BundleParser.java:303` |
| `ResultUtils.readTableOfContents` | `ResultUtils.java:65` (not reproduced), `:119` |
| `SdkToolsLocator.extractAapt2` | `SdkToolsLocator.java:122` |
| `ZipUtils.openZipFile` | `ZipUtils.java:64` |
| `FilePreconditions.checkDirectoryExistsAndEmpty` | `FilePreconditions.java:85` |
| `ApkBreakdownGenerator.calculateBreakdown` | `ApkBreakdownGenerator.java:58` |
| `ApkTransparencyCheckUtils.checkTransparency` | `ApkSignatureVerifier.java:43` |

bundletool declares no API as internal, so every public method of a public
class that a client can call counts. bundletool itself calls three of the 15
"other" methods only with paths in a temporary directory that it made
(`SdkAsar.buildFromZip`, `BundleParser.getModulesZip`,
`SdkToolsLocator.extractAapt2`); a client reaches those only by calling them
directly. The 21 from builder setters are how a Java program runs a
bundletool command.

`DexMerger.merge`, as `D8DexMerger` implements it, also calls `toFile()` on a
parameter (`D8DexMerger.java:123`, the output directory). It is not counted
and not annotated: the constructors of `D8DexMerger` are not public and
bundletool makes its instances by dependency injection, so a client cannot
call it, and bundletool passes it a temporary directory.

The warning at `DdmlibDevice.java:178` has the key
`type.arguments.not.inferred`: the checker reports the method reference
`Path::toFile` on a stream of `@MaybeToFileSupported` paths as a failed
inference, not as a call of `toFile()`.

### Uses of `toFile()` that have no warning (44)

| Reason | Uses | Where |
|---|---:|---|
| The checker proves the call safe: it follows `FileSystems.getDefault().equals(path.getFileSystem())` | 1 | JUnit `TempDirDeletionStrategy.java:347` |
| The library makes the path: a temporary file, `Paths.get(String)`, `File.toPath()`, the working directory, a code source, a URL | 26 | Liquibase 5, maven-resolver 4, spring-boot-loader 5, Hutool 6, bundletool 5, JUnit 1 |
| Only internal or non-public API can supply the path | 17 | fabric-loader 14 (`impl` packages and the implementations of deprecated `File` accessors, whose paths the launcher sets), JUnit 1 (`ColorPalette`, `@API(status = INTERNAL)`), bundletool 2 (`InstallMultiApksCommand`, whose builder setters are not public, and `D8DexMerger`, whose constructors are not public) |

### False positives of the PathToFile Checker (31)

| Cause | Warnings | Where |
|---|---:|---|
| A `Path` or `FileSystem` implementation must repeat the JDK's `@PolyToFileSupported` signatures, but its paths are never on the default file system | 2 | spring-boot-loader 2 |
| The scheme of a URI or URL is not tracked | 11 | Hutool 6, fabric-loader 2, bundletool 1, spring-boot-loader 1, JUnit 1 |
| The qualifier leaks into generic code that has nothing to do with paths | 1 | Hutool 1 |
| The exception is caught, or a check elsewhere excludes the case | 4 | JUnit 4 |
| Generics are invariant | 6 | bundletool 5, fabric-loader 1 |
| The path is passed to code that has no annotations | 3 | bundletool 2, fabric-loader 1 |
| Other | 4 | maven-resolver 2, bundletool 2 |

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

**URI scheme (11).** `Paths.get(URI)` returns `@MaybeToFileSupported`, because
a `jar:` URI gives a path in a zip file system. In these places the URI has the
`file` scheme or the path is never passed to `toFile()`:

- Hutool `WatchMonitor.java:117`, `:199`, `:211` and `WatchUtil.java:63`,
  `:179`, `:301`: the path is registered with the default file system's
  `WatchService`. A path of another file system fails there with
  `ProviderMismatchException`, and `toFile()` is not called on it.
- fabric-loader `UrlUtil.java:47`, `:59`: the URL is a code source, and the
  `jar:` case is handled before.
- bundletool `SdkToolsLocator.java:98`: the branch is taken only when the
  URL's protocol is not `jar`. (Before step 3 there was a second warning here,
  about the type of the predicate `AAPT2_MATCHER`; it now accepts
  `@MaybeToFileSupported` paths.)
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

**Caught, or excluded by a check elsewhere (4).** All in JUnit, which
documents that a temporary directory may be on another file system and
handles it:

- `UriSource.java:63`, `:66`: the calls are in a `try` whose
  `catch (RuntimeException)` falls back to another representation.
- `TempDirDeletionStrategy.java:321`: the call is in a `try` with
  `catch (UnsupportedOperationException)`, commented "Might happen when the
  `TempDirFactory` uses a custom `FileSystem`".
- `TempDirectory.java:231`: `toFile()` is called only when a `File` was
  asked for, and the constructor of `CloseablePath` has already thrown an
  exception if the directory is then not on the default file system.

The last two appeared with step 3, when the return type of
`TempDirFactory.createTempDirectory` and the parameter of
`TempDirDeletionStrategy.delete` became `@MaybeToFileSupported`. A third
call, `TempDirDeletionStrategy.java:347`, got no warning: it is inside
`if (FileSystems.getDefault().equals(path.getFileSystem()))`, which the
checker understands.

**Invariant generics (6).** A collection of `@ToFileSupported` paths is used
where the declared type is a collection of `@MaybeToFileSupported` paths.
That is safe for these immutable collections, but `ImmutableList<Path>` and
`ImmutableList<@MaybeToFileSupported Path>` are unrelated types.

- fabric-loader `ModContainerImpl.java:134`: a `List<Path>` is returned as a
  `List<@MaybeToFileSupported Path>`.
- bundletool `BuildApksCommand.java:914`, `:917`, `BuildBundleCommand.java:184`,
  `BuildSdkBundleCommand.java:175`: paths from command-line flags are passed to
  a builder setter whose parameter became a collection of
  `@MaybeToFileSupported` paths in step 3.
- bundletool `ApkModeTransparencyChecker.java:42`: a list of extracted
  temporary files is passed to `ApkTransparencyCheckUtils.checkTransparency`.

**Code without annotations (3).** A `@MaybeToFileSupported` path is passed to
a method of another library, whose unannotated parameter is
`@ToFileSupported`.

- bundletool `GZipUtils.java:36`: Guava's `MoreFiles.asByteSource`. The
  bytecode of `MoreFiles` (Guava 32.0.1) does not call `toFile()`.
- bundletool `InstallMultiApksCommand.java:679`: the constructor of a class
  that AutoValue generates. The run reads generated classes from the released
  jar, where they have no annotations.
- fabric-loader `RuntimeModRemapper.java:171`: a path in a zip file system is
  passed to tiny-remapper. Whether tiny-remapper calls `toFile()` on it was
  not examined.

**Other (4).**

- maven-resolver `WagonTransporter.java:447`, `:508`: `tempFile.getPath()` is a
  file that `Files.createTempFile` made, or one next to a `File`. The interface
  `PathProcessor.TempFile` cannot say so, because it also wraps temporary files
  next to a local repository path.
- bundletool `SdkToolsLocator.java:220`, `:247`: the paths come from a
  `FileSystem` field that is the default file system except in tests, which
  inject another one.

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

- **Warnings asked for 207 annotations; client paths needed 180 more.** Steps
  1 and 2 gave 160 qualifiers and 47 class-level defaults, 73 of them in
  maven-resolver (26 qualifiers and the 47 defaults); the other six libraries
  needed 6 to 44 qualifiers each. Step 3 added 180 qualifiers: 105 in
  bundletool, 37 in JUnit, 22 in Hutool, 10 in spring-boot-loader, 5 in
  maven-resolver and 1 in Liquibase. No warning points to where step 3's
  annotations go: each use of `toFile()` has to be traced by hand to a public
  entry point.
- **Client paths cascade through a whole command.** In bundletool, one
  `@MaybeToFileSupported` builder property makes the getter, the setter and
  each helper that the path goes through need the annotation. The return type
  of `ExtractApksCommand.execute()` had to change too, because in one mode it
  returns paths inside the client's directory, and with it the install
  commands, `Device.installApks` and `Aapt2Command.dumpBadging`.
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
   of the Checker Framework"). A method reference `Path::toFile` on
   `@MaybeToFileSupported` paths is reported as `type.arguments.not.inferred`
   for `Stream.map`, with no mention of `toFile()` (bundletool
   `DdmlibDevice.java:178`).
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
8. **The default hides every method that calls `toFile()` on a parameter.**
   An unannotated `Path` parameter is `@ToFileSupported`, so such a method
   gets no warning, and neither does a library that is checked without its
   clients. 50 of the 70 true positives appeared only after the public entry
   points had been annotated by hand (step 3 of the procedure). An option that
   makes the `Path` parameters and builder properties of public methods
   `@MaybeToFileSupported` by default would report them without annotations.
9. **The checker follows a test of the path's file system.** After
   `if (FileSystems.getDefault().equals(path.getFileSystem()))`, `toFile()`
   on a `@MaybeToFileSupported` path is accepted (JUnit
   `TempDirDeletionStrategy.java:347`). It does not follow a check that is in
   another method (JUnit `TempDirectory.java:231`), nor a `catch` of the
   exception.
10. **Collections of paths.** A parameter of type
    `ImmutableList<@MaybeToFileSupported Path>` rejects an
    `ImmutableList<Path>` argument. 6 false positives have this cause, 5 of
    them at calls of the builder setters that step 3 annotated.

## The latest releases

The same procedure, without step 3 (client paths), was first run on each
subject's latest release, without the two options above and without
suppressions. Counted as above, that run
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
- **The 50 true positives on client paths rest on a judgment.** They count a
  public method that calls `toFile()` on a caller's path as wrong unless its
  documentation restricts the path, and no documentation does. Someone who
  reads "needs a `File`" as an implicit restriction would count them as 50
  correct uses of the default, and the result as 20 true positives. Which
  methods are client-facing is a second judgment: any public or protected
  method of a public class that a client can call counts, except in JUnit's
  internal API and fabric-loader's `impl` packages. 15 of bundletool's 36 are
  in public helper methods, three of which bundletool itself calls only with
  paths that it made.
- **8 true positives cannot be made to throw on their own.** Each is behind
  an earlier `toFile()` call that throws first (see "Reproduction"). They are
  counted because they are the same defect and a fix has to change them too;
  without them the true positives are 62.
- **Some reproductions build their inputs.** The `DdmlibDevice` cases use a
  fake device, the `MergeableMetadata` case an implementation made with a
  proxy, and the Hutool `PathUtil.del` case an in-memory file system with
  permissions. Each calls only public API, but none is a complete client
  program.
- **Step 3 was done by reading code.** Each use of `toFile()` was traced to
  its origin by hand, with a javac plugin that listed the enclosing method
  and the kind of the receiver. A client path that reaches `toFile()` only
  inside another library (as in problem 5) is found only if a warning points
  to it.
- **Annotated sources were not built by the subjects' own builds.** That would
  need `checker-qual` as a dependency of each subject.

## Files

`README.md` lists the files in this directory and how to rerun everything.
