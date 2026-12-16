import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import org.apache.maven.wagon.providers.file.FileWagon;
import org.eclipse.aether.DefaultRepositorySystemSession;
import org.eclipse.aether.RepositoryEvent;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.deployment.DeployRequest;
import org.eclipse.aether.generator.sigstore.SigstoreSignatureArtifactGeneratorFactory;
import org.eclipse.aether.impl.UpdateCheck;
import org.eclipse.aether.internal.impl.DefaultPathProcessor;
import org.eclipse.aether.metadata.DefaultMetadata;
import org.eclipse.aether.metadata.MergeableMetadata;
import org.eclipse.aether.metadata.Metadata;
import org.eclipse.aether.repository.LocalArtifactRequest;
import org.eclipse.aether.repository.LocalArtifactResult;
import org.eclipse.aether.repository.LocalMetadataRequest;
import org.eclipse.aether.repository.LocalMetadataResult;
import org.eclipse.aether.repository.LocalRepository;
import org.eclipse.aether.repository.RemoteRepository;
import org.eclipse.aether.spi.artifact.ArtifactPredicate;
import org.eclipse.aether.spi.connector.ArtifactDownload;
import org.eclipse.aether.spi.connector.MetadataDownload;
import org.eclipse.aether.transfer.TransferResource;
import org.eclipse.aether.util.artifact.SubArtifact;
import org.eclipse.aether.spi.connector.transport.GetTask;
import org.eclipse.aether.spi.connector.transport.PutTask;
import org.eclipse.aether.spi.connector.transport.Transporter;
import org.eclipse.aether.transport.wagon.WagonProvider;
import org.eclipse.aether.transport.wagon.WagonTransporterFactory;

/**
 * Runs the released maven-resolver 2.0.26 with a local repository on Jimfs, which the project's
 * own demo (maven-resolver-demo-snippets, Booter.java) does too. Each case prints the exception
 * that the call throws.
 */
public class Repro {

  public static void main(String[] args) throws Exception {
    FileSystem jimfs = Jimfs.newFileSystem(Configuration.unix());
    Path localRepo = Files.createDirectories(jimfs.getPath("/repo"));
    Path remoteDir = Files.createTempDirectory("remote-repo");
    Files.writeString(remoteDir.resolve("a.txt"), "hello");
    Path inLocalRepo = localRepo.resolve("a.txt");

    // The Wagon transport, when it downloads to or uploads from the local repository.
    DefaultRepositorySystemSession session = new DefaultRepositorySystemSession(h -> false);
    RemoteRepository remote =
        new RemoteRepository.Builder("remote", "default", remoteDir.toUri().toString()).build();
    WagonProvider wagons =
        new WagonProvider() {
          @Override
          public org.apache.maven.wagon.Wagon lookup(String roleHint) {
            return new FileWagon();
          }

          @Override
          public void release(org.apache.maven.wagon.Wagon wagon) {}
        };
    WagonTransporterFactory factory =
        new WagonTransporterFactory(wagons, (wagon, configuration) -> {}, new DefaultPathProcessor());
    try (Transporter transporter = factory.newInstance(session, remote)) {
      run(
          "WagonTransporter.get, data path in the local repository",
          () -> {
            transporter.get(new GetTask(URI.create("a.txt")).setDataPath(inLocalRepo));
            return Files.readString(inLocalRepo);
          });
      Files.writeString(inLocalRepo, "hello");
      run(
          "WagonTransporter.put, data path in the local repository",
          () -> {
            transporter.put(new PutTask(URI.create("b.txt")).setDataPath(inLocalRepo));
            return Files.readString(remoteDir.resolve("b.txt"));
          });
    }

    // MergeableMetadata.merge(Path, Path), which DefaultInstaller and DefaultDeployer call with a
    // path in the local repository. Its default implementation calls the deprecated
    // merge(File, File).
    MergeableMetadata metadata =
        (MergeableMetadata)
            java.lang.reflect.Proxy.newProxyInstance(
                Repro.class.getClassLoader(),
                new Class<?>[] {MergeableMetadata.class},
                (proxy, method, methodArgs) ->
                    method.isDefault()
                        ? java.lang.reflect.InvocationHandler.invokeDefault(
                            proxy, method, methodArgs)
                        : null);
    run(
        "MergeableMetadata.merge(Path, Path)",
        () -> {
          metadata.merge(inLocalRepo, inLocalRepo);
          return "merged";
        });
    // The same line makes a second call, on the second path; it is reached only if the first
    // path is on the default file system.
    run(
        "MergeableMetadata.merge(Path, Path), only the second path in the local repository",
        () -> {
          metadata.merge(remoteDir.resolve("a.txt"), inLocalRepo);
          return "merged";
        });

    // The deprecated accessors that return a File.
    DefaultArtifact artifact = new DefaultArtifact("g:a:1");
    DefaultMetadata defaultMetadata =
        new DefaultMetadata("g", "a", "1", "maven-metadata.xml", Metadata.Nature.RELEASE, inLocalRepo);
    run("LocalRepository.getBasedir()", () -> new LocalRepository(localRepo).getBasedir());
    run(
        "RepositoryEvent.getFile()",
        () ->
            new RepositoryEvent.Builder(session, RepositoryEvent.EventType.ARTIFACT_INSTALLED)
                .setPath(inLocalRepo)
                .build()
                .getFile());
    run("DefaultArtifact.getFile()", () -> artifact.setPath(inLocalRepo).getFile());
    run("SubArtifact.getFile()", () -> new SubArtifact(artifact, "sources", "jar", inLocalRepo).getFile());
    run("DefaultMetadata.getFile()", () -> defaultMetadata.getFile());
    run(
        "LocalArtifactResult.getFile()",
        () ->
            new LocalArtifactResult(new LocalArtifactRequest(artifact, null, null))
                .setPath(inLocalRepo)
                .getFile());
    run(
        "LocalMetadataResult.getFile()",
        () ->
            new LocalMetadataResult(new LocalMetadataRequest(defaultMetadata, null, null))
                .setPath(inLocalRepo)
                .getFile());
    run(
        "TransferResource.getFile()",
        () -> new TransferResource("remote", "file:/remote", "a.txt", inLocalRepo, null, null).getFile());
    run("ArtifactTransfer.getFile()", () -> new ArtifactDownload().setPath(inLocalRepo).getFile());
    run("MetadataTransfer.getFile()", () -> new MetadataDownload().setPath(inLocalRepo).getFile());
    run(
        "GetTask.getDataFile()",
        () -> new GetTask(URI.create("a.txt")).setDataPath(inLocalRepo).getDataFile());
    run(
        "PutTask.getDataFile()",
        () -> new PutTask(URI.create("a.txt")).setDataPath(inLocalRepo).getDataFile());
    run("UpdateCheck.getFile()", () -> new UpdateCheck<>().setPath(inLocalRepo).getFile());

    // The Sigstore generator, when it signs an artifact whose file is in the local repository.
    // Building the signer downloads the public Sigstore trust root; the call of toFile() is
    // inside sigstore-java and comes before anything is signed.
    DefaultRepositorySystemSession sigstoreSession = new DefaultRepositorySystemSession(h -> false);
    sigstoreSession.setConfigProperty("aether.generator.sigstore.enabled", "true");
    ArtifactPredicate everyArtifact =
        new ArtifactPredicate() {
          @Override
          public boolean isWithoutChecksum(Artifact a) {
            return false;
          }

          @Override
          public boolean isChecksum(Artifact a) {
            return false;
          }
        };
    run(
        "SigstoreSignatureArtifactGeneratorFactory ... generate(), artifact in the local repository",
        () ->
            new SigstoreSignatureArtifactGeneratorFactory(s -> everyArtifact, new DefaultPathProcessor())
                .newInstance(
                    sigstoreSession, new DeployRequest().addArtifact(artifact.setPath(inLocalRepo)))
                .generate(java.util.List.of()));
    run(
        "new IpcNamedLockFactory(Path), then lockShared",
        () ->
            new org.eclipse.aether.named.ipc.IpcNamedLockFactory(jimfs.getPath("/ipc"))
                .getLock(org.eclipse.aether.named.NamedLockKey.of("key", "resource"))
                .lockShared(1, java.util.concurrent.TimeUnit.SECONDS));
  }

  private static void run(String what, Callable<?> call) {
    try {
      System.out.println(what + ": no exception, result " + call.call());
    } catch (Throwable t) {
      // A call may catch the exception and fail with another one that has it as a suppressed
      // exception; report that one then.
      Throwable root = t;
      String how = "";
      if (!(t instanceof UnsupportedOperationException) && t.getSuppressed().length > 0) {
        root = t.getSuppressed()[0];
        how = t + ", with suppressed exception ";
      }
      // The caller of Path.toFile(), and the first frame of maven-resolver if that is another one.
      StackTraceElement at = root.getStackTrace().length > 1 ? root.getStackTrace()[1] : null;
      String from = "";
      for (StackTraceElement frame : root.getStackTrace()) {
        if (frame.getClassName().startsWith("org.eclipse.aether")) {
          from = frame.equals(at) ? "" : "\n    called from " + frame;
          break;
        }
      }
      System.out.println(what + ": " + how + root + "\n    at " + at + from);
    }
  }
}
