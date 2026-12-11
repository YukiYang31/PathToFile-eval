import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import org.apache.maven.wagon.providers.file.FileWagon;
import org.eclipse.aether.DefaultRepositorySystemSession;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.internal.impl.DefaultPathProcessor;
import org.eclipse.aether.metadata.MergeableMetadata;
import org.eclipse.aether.repository.LocalRepository;
import org.eclipse.aether.repository.RemoteRepository;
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

    // The deprecated accessors that return a File.
    run("LocalRepository.getBasedir()", () -> new LocalRepository(localRepo).getBasedir());
    run(
        "Artifact.getFile()",
        () -> new DefaultArtifact("g:a:1").setPath(inLocalRepo).getFile());
  }

  private static void run(String what, Callable<?> call) {
    try {
      System.out.println(what + ": no exception, result " + call.call());
    } catch (Throwable t) {
      StackTraceElement at = t.getStackTrace().length > 1 ? t.getStackTrace()[1] : null;
      System.out.println(what + ": " + t + "\n    at " + at);
    }
  }
}
