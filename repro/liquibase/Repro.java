import java.io.File;
import java.io.FileOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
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
      r.openOutputStream(new OpenOptions().setCreateIfNeeded(true)).close();
      System.out.println("no exception");
    }
  }
}
