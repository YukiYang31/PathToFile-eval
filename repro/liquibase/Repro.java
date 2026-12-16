import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import liquibase.resource.FileSystemResourceAccessor;
import liquibase.resource.OpenOptions;
import liquibase.resource.Resource;
import liquibase.resource.ZipResourceAccessor;

public class Repro {
  public static void main(String[] args) throws Exception {
    File zip = File.createTempFile("changelogs", ".zip");
    try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
      out.putNextEntry(new ZipEntry("db/changelog.xml"));
      out.write("<x/>".getBytes());
      out.closeEntry();
    }
    try (ZipResourceAccessor accessor = new ZipResourceAccessor(zip)) {
      Resource r = accessor.get("db/changelog.xml").resolveSibling("out/new.sql");
      System.out.println(r.getClass().getName() + " exists=" + r.exists());
      try {
        r.openOutputStream(new OpenOptions().setCreateIfNeeded(true)).close();
        System.out.println("PathResource.openOutputStream: no exception");
      } catch (UnsupportedOperationException e) {
        System.out.println("PathResource.openOutputStream: " + e + "\n    at " + e.getStackTrace()[1]);
      }
    }
    // The protected FileSystemResourceAccessor.addRootPath(Path), with a path inside the zip file.
    try (FileSystem fs = FileSystems.newFileSystem(zip.toPath())) {
      try {
        new Accessor(fs.getPath("/db"));
        System.out.println("FileSystemResourceAccessor.addRootPath(Path): no exception");
      } catch (UnsupportedOperationException e) {
        System.out.println(
            "FileSystemResourceAccessor.addRootPath(Path): " + e + "\n    at " + e.getStackTrace()[1]);
      }
    }
  }

  @SuppressWarnings("deprecation")
  private static class Accessor extends FileSystemResourceAccessor {
    Accessor(Path root) {
      addRootPath(root);
    }
  }
}
