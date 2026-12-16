import cn.hutool.core.img.Img;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.io.file.FileMode;
import cn.hutool.core.io.file.PathUtil;
import cn.hutool.core.io.resource.FileResource;
import com.github.marschall.memoryfilesystem.MemoryFileSystemBuilder;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.Callable;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Calls public methods of the released hutool-core 5.8.48 that take a Path, with a path inside a
 * zip file or in an in-memory file system. Each case prints the exception that the call throws.
 */
public class Repro {

  public static void main(String[] args) throws Exception {
    File zip = File.createTempFile("files", ".zip");
    try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
      out.putNextEntry(new ZipEntry("dir/a.png"));
      out.write(new byte[] {1, 2, 3});
      out.closeEntry();
    }
    try (FileSystem fs = FileSystems.newFileSystem(zip.toPath())) {
      Path file = fs.getPath("/dir/a.png");
      Path dir = fs.getPath("/dir");
      run("Img.from(Path)", () -> Img.from(file));
      run("new FileResource(Path)", () -> new FileResource(file));
      run("FileUtil.createRandomAccessFile(Path, FileMode)", () -> FileUtil.createRandomAccessFile(file, FileMode.r));
      run("PathUtil.loopFiles(Path, FileFilter) on a file", () -> PathUtil.loopFiles(file, null));
      run("PathUtil.loopFiles(Path, FileFilter) on a directory", () -> PathUtil.loopFiles(dir, null));
    }
    // PathUtil.del calls toFile() only after Files.delete has thrown an AccessDeniedException. The
    // zip file system never throws one; an in-memory file system with POSIX permissions does, for
    // a file in a directory that is not writable.
    try (FileSystem fs = MemoryFileSystemBuilder.newLinux().build()) {
      Path readOnlyDir = Files.createDirectory(fs.getPath("/read-only"));
      Path file = Files.createFile(readOnlyDir.resolve("a.txt"));
      Files.setPosixFilePermissions(readOnlyDir, PosixFilePermissions.fromString("r-xr-xr-x"));
      run("PathUtil.del(Path) on a file in a directory that is not writable", () -> PathUtil.del(file));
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
