import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.boot.loader.zip.CloseableDataBlock;
import org.springframework.boot.loader.zip.ZipContent;

/**
 * Calls ZipContent.open(Path) of the released spring-boot-loader 4.2.0 with the path of a zip file
 * that is inside another zip file, and reads an entry after the thread has been interrupted. The
 * case prints the exception that the read throws.
 */
public class Repro {

  public static void main(String[] args) throws Exception {
    // inner.zip has one stored entry that is larger than the 10 KB buffer of FileDataBlock.
    byte[] data = new byte[50_000];
    new Random(0).nextBytes(data);
    ByteArrayOutputStream inner = new ByteArrayOutputStream();
    try (ZipOutputStream out = new ZipOutputStream(inner)) {
      ZipEntry entry = new ZipEntry("a.bin");
      entry.setMethod(ZipEntry.STORED);
      entry.setSize(data.length);
      CRC32 crc = new CRC32();
      crc.update(data);
      entry.setCrc(crc.getValue());
      out.putNextEntry(entry);
      out.write(data);
      out.closeEntry();
    }
    File outer = File.createTempFile("outer", ".zip");
    try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(outer))) {
      out.putNextEntry(new ZipEntry("inner.zip"));
      out.write(inner.toByteArray());
      out.closeEntry();
    }
    try (FileSystem fs = FileSystems.newFileSystem(outer.toPath())) {
      Path innerPath = fs.getPath("/inner.zip");
      run(
          "ZipContent.open(Path), then a read on an interrupted thread",
          () -> {
            try (ZipContent content = ZipContent.open(innerPath);
                CloseableDataBlock block = content.getEntry("a.bin").openContent()) {
              Thread.currentThread().interrupt();
              try {
                // Position 30,000 is outside the buffer that opening the entry filled.
                return block.read(ByteBuffer.allocate(16), 30_000);
              } finally {
                Thread.interrupted();
              }
            }
          });
    }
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
