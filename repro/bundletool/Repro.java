import com.android.aapt.Resources.Item;
import com.android.aapt.Resources.Primitive;
import com.android.aapt.Resources.XmlAttribute;
import com.android.aapt.Resources.XmlElement;
import com.android.aapt.Resources.XmlNamespace;
import com.android.aapt.Resources.XmlNode;
import com.android.bundle.Devices.DeviceSpec;
import com.android.bundle.SdkModulesConfigOuterClass.RuntimeEnabledSdkVersion;
import com.android.bundle.SdkModulesConfigOuterClass.SdkModulesConfig;
import com.android.tools.build.bundletool.commands.AddTransparencyCommand;
import com.android.tools.build.bundletool.commands.BuildApksCommand;
import com.android.tools.build.bundletool.commands.BuildBundleCommand;
import com.android.tools.build.bundletool.commands.BuildSdkApksCommand;
import com.android.tools.build.bundletool.commands.BuildSdkApksForAppCommand;
import com.android.tools.build.bundletool.commands.BuildSdkAsarCommand;
import com.android.tools.build.bundletool.commands.BuildSdkBundleCommand;
import com.android.tools.build.bundletool.commands.CheckTransparencyCommand;
import com.android.tools.build.bundletool.commands.DumpCommand;
import com.android.tools.build.bundletool.commands.DumpManagerUtils;
import com.android.tools.build.bundletool.commands.DumpSdkBundleCommand;
import com.android.tools.build.bundletool.commands.ExtractApksCommand;
import com.android.tools.build.bundletool.commands.ValidateBundleCommand;
import com.android.tools.build.bundletool.device.DdmlibDevice;
import com.android.tools.build.bundletool.device.Device.InstallOptions;
import com.android.tools.build.bundletool.device.Device.PushOptions;
import com.android.tools.build.bundletool.model.SdkAsar;
import com.android.tools.build.bundletool.model.ZipPath;
import com.android.tools.build.bundletool.model.utils.ApkSizeUtils;
import com.android.tools.build.bundletool.model.utils.BundleParser;
import com.android.tools.build.bundletool.model.utils.ResultUtils;
import com.android.tools.build.bundletool.model.utils.SdkToolsLocator;
import com.android.tools.build.bundletool.model.utils.ZipUtils;
import com.android.tools.build.bundletool.model.utils.files.FilePreconditions;
import com.android.tools.build.bundletool.size.ApkBreakdownGenerator;
import com.android.tools.build.bundletool.transparency.ApkTransparencyCheckUtils;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import shadow.bundletool.com.android.ddmlib.IDevice;
import shadow.bundletool.com.android.ddmlib.IShellOutputReceiver;

/**
 * Calls public methods of the released bundletool 1.18.3 with paths inside a zip file. Each case
 * prints the exception that the call throws and the frame that called {@code Path.toFile()}.
 */
public class Repro {

  private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

  public static void main(String[] args) throws Exception {
    Path dir = Files.createTempDirectory("bundletool-repro");

    // Valid inputs on the default file system, for the calls that are reached only after
    // bundletool has read another input.
    Path appModule = dir.resolve("base.zip");
    writeZip(appModule, "manifest/AndroidManifest.xml", manifest("com.app").toByteArray());
    Path appBundle = dir.resolve("app.aab");
    BuildBundleCommand.builder()
        .setModulesPaths(ImmutableList.of(appModule))
        .setOutputPath(appBundle)
        .build()
        .execute();
    SdkModulesConfig sdkModulesConfig =
        SdkModulesConfig.newBuilder()
            .setSdkPackageName("com.sdk")
            .setSdkVersion(RuntimeEnabledSdkVersion.newBuilder().setMajor(1))
            .setSdkProviderClassName("com.sdk.Provider")
            .build();
    Path sdkModule = dir.resolve("sdk").resolve("base.zip");
    Files.createDirectories(sdkModule.getParent());
    writeZip(sdkModule, "manifest/AndroidManifest.xml", manifest("com.sdk").toByteArray());
    Path sdkBundle = dir.resolve("sdk.asb");
    BuildSdkBundleCommand.builder()
        .setModulesPaths(ImmutableList.of(sdkModule))
        .setSdkModulesConfig(sdkModulesConfig)
        .setOutputPath(sdkBundle)
        .build()
        .execute();
    Path sdkArchive = dir.resolve("sdk.asar");
    BuildSdkAsarCommand.builder().setSdkBundlePath(sdkBundle).setOutputFile(sdkArchive).build().execute();

    // The same files inside a zip file.
    Path zip = dir.resolve("inputs.zip");
    try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip.toFile()))) {
      for (String name :
          new String[] {
            "app.aab", "app.apks", "empty/", "out/", "sdk.asb", "sdk.asar", "base.zip", "a.apk",
            "meta.txt", "api.jar"
          }) {
        out.putNextEntry(new ZipEntry(name));
        out.closeEntry();
      }
    }
    try (FileSystem fs = FileSystems.newFileSystem(zip)) {
      Path aab = fs.getPath("/app.aab");
      Path apks = fs.getPath("/app.apks");
      Path emptyDir = fs.getPath("/empty");
      Path asb = fs.getPath("/sdk.asb");
      Path asar = fs.getPath("/sdk.asar");
      Path module = fs.getPath("/base.zip");
      Path apk = fs.getPath("/a.apk");
      Path meta = fs.getPath("/meta.txt");

      System.out.println("# Setters of command builders");
      run(
          "AddTransparencyCommand.builder().setBundlePath(Path) ... execute()",
          () -> {
            AddTransparencyCommand.builder()
                .setBundlePath(aab)
                .setOutputPath(dir.resolve("transparent.aab"))
                .build()
                .execute();
            return null;
          });
      run(
          "BuildApksCommand.builder().setBundlePath(Path) ... execute()",
          () ->
              BuildApksCommand.builder()
                  .setBundlePath(aab)
                  .setOutputFile(dir.resolve("out1.apks"))
                  .build()
                  .execute());
      run(
          "BuildApksCommand.builder().setRuntimeEnabledSdkArchivePaths(ImmutableSet<Path>) ... execute()",
          () ->
              BuildApksCommand.builder()
                  .setBundlePath(appBundle)
                  .setRuntimeEnabledSdkArchivePaths(ImmutableSet.of(asar))
                  .setOutputFile(dir.resolve("out2.apks"))
                  .build()
                  .execute());
      run(
          "BuildApksCommand.builder().setRuntimeEnabledSdkBundlePaths(ImmutableSet<Path>) ... execute()",
          () ->
              BuildApksCommand.builder()
                  .setBundlePath(appBundle)
                  .setRuntimeEnabledSdkBundlePaths(ImmutableSet.of(asb))
                  .setOutputFile(dir.resolve("out3.apks"))
                  .build()
                  .execute());
      run(
          "BuildBundleCommand.builder().addMetadataFile(String, String, Path)",
          () -> BuildBundleCommand.builder().addMetadataFile("com.app", "meta.txt", meta));
      run(
          "BuildBundleCommand.builder().setMainDexListFile(Path)",
          () -> BuildBundleCommand.builder().setMainDexListFile(meta));
      run(
          "BuildBundleCommand.builder().setModulesPaths(ImmutableList<Path>) ... execute()",
          () -> {
            BuildBundleCommand.builder()
                .setModulesPaths(ImmutableList.of(module))
                .setOutputPath(dir.resolve("out4.aab"))
                .build()
                .execute();
            return null;
          });
      run(
          "BuildSdkApksCommand.builder().setSdkBundlePath(Path) ... execute()",
          () ->
              BuildSdkApksCommand.builder()
                  .setSdkBundlePath(asb)
                  .setOutputFile(dir.resolve("out5.apks"))
                  .build()
                  .execute());
      run(
          "BuildSdkApksCommand.builder().setSdkArchivePath(Path) ... execute()",
          () ->
              BuildSdkApksCommand.builder()
                  .setSdkArchivePath(asar)
                  .setOutputFile(dir.resolve("out6.apks"))
                  .build()
                  .execute());
      run(
          "BuildSdkApksForAppCommand.builder().setSdkBundlePath(Path) ... execute()",
          () ->
              BuildSdkApksForAppCommand.builder()
                  .setSdkBundlePath(asb)
                  .setInheritedAppProperties(
                      com.android.bundle.RuntimeEnabledSdkConfigProto
                          .SdkSplitPropertiesInheritedFromApp.getDefaultInstance())
                  .setOutputFile(dir.resolve("out7.apks"))
                  .build()
                  .execute());
      run(
          "BuildSdkApksForAppCommand.builder().setSdkArchivePath(Path) ... execute()",
          () ->
              BuildSdkApksForAppCommand.builder()
                  .setSdkArchivePath(asar)
                  .setInheritedAppProperties(
                      com.android.bundle.RuntimeEnabledSdkConfigProto
                          .SdkSplitPropertiesInheritedFromApp.getDefaultInstance())
                  .setOutputFile(dir.resolve("out8.apks"))
                  .build()
                  .execute());
      run(
          "BuildSdkAsarCommand.builder().setSdkBundlePath(Path) ... execute()",
          () ->
              BuildSdkAsarCommand.builder()
                  .setSdkBundlePath(asb)
                  .setOutputFile(dir.resolve("out9.asar"))
                  .build()
                  .execute());
      run(
          "BuildSdkBundleCommand.builder().addMetadataFile(String, String, Path)",
          () -> BuildSdkBundleCommand.builder().addMetadataFile("com.sdk", "meta.txt", meta));
      run(
          "BuildSdkBundleCommand.builder().setModulesPaths(ImmutableList<Path>) ... execute()",
          () -> {
            BuildSdkBundleCommand.builder()
                .setModulesPaths(ImmutableList.of(module))
                .setSdkModulesConfig(sdkModulesConfig)
                .setOutputPath(dir.resolve("out10.asb"))
                .build()
                .execute();
            return null;
          });
      run(
          "BuildSdkBundleCommand.builder().setSdkInterfaceDescriptors(Path) ... execute()",
          () -> {
            BuildSdkBundleCommand.builder()
                .setModulesPaths(ImmutableList.of(sdkModule))
                .setSdkModulesConfig(sdkModulesConfig)
                .setSdkInterfaceDescriptors(fs.getPath("/api.jar"))
                .setOutputPath(dir.resolve("out11.asb"))
                .build()
                .execute();
            return null;
          });
      for (DumpCommand.DumpTarget target :
          new DumpCommand.DumpTarget[] {
            DumpCommand.DumpTarget.RESOURCES,
            DumpCommand.DumpTarget.CONFIG,
            DumpCommand.DumpTarget.RUNTIME_ENABLED_SDK_CONFIG
          }) {
        run(
            "DumpCommand.builder().setBundlePath(Path) ... execute(), dump target " + target,
            () -> {
              DumpCommand.builder().setBundlePath(aab).setDumpTarget(target).build().execute();
              return null;
            });
      }
      run(
          "DumpSdkBundleCommand.builder().setBundlePath(Path) ... execute(), dump target RESOURCES",
          () -> {
            DumpSdkBundleCommand.builder()
                .setBundlePath(asb)
                .setDumpTarget(DumpSdkBundleCommand.DumpTarget.RESOURCES)
                .build()
                .execute();
            return null;
          });
      run(
          "ExtractApksCommand.builder().setApksArchivePath(Path) ... execute()",
          () ->
              ExtractApksCommand.builder()
                  .setApksArchivePath(apks)
                  .setDeviceSpec(DeviceSpec.getDefaultInstance())
                  .build()
                  .execute());
      run(
          "ValidateBundleCommand.builder().setBundlePath(Path).build().execute()",
          () -> {
            ValidateBundleCommand.builder().setBundlePath(aab).build().execute();
            return null;
          });
      run(
          "CheckTransparencyCommand.builder().setBundlePath(Path) ... execute(), mode BUNDLE",
          () -> {
            CheckTransparencyCommand.builder()
                .setMode(CheckTransparencyCommand.Mode.BUNDLE)
                .setBundlePath(aab)
                .build()
                .execute();
            return null;
          });

      System.out.println("# Other public methods");
      run(
          "DumpManagerUtils.extractAndParseFromSdkBundle(Path, ZipPath, ProtoParser)",
          () ->
              DumpManagerUtils.extractAndParseFromSdkBundle(
                  asb, ZipPath.create("a"), InputStream::readAllBytes));
      run(
          "DumpManagerUtils.extractAndParseFromAppBundle(Path, ZipPath, ProtoParser)",
          () ->
              DumpManagerUtils.extractAndParseFromAppBundle(
                  aab, ZipPath.create("a"), InputStream::readAllBytes));
      // A device on which every shell command succeeds and every other method does nothing.
      IDevice idevice =
          (IDevice)
              Proxy.newProxyInstance(
                  IDevice.class.getClassLoader(),
                  new Class<?>[] {IDevice.class},
                  (proxy, method, methodArgs) -> {
                    if (method.getName().equals("executeShellCommand")) {
                      for (Object arg : methodArgs) {
                        if (arg instanceof IShellOutputReceiver) {
                          IShellOutputReceiver receiver = (IShellOutputReceiver) arg;
                          receiver.addOutput("OK\n".getBytes(), 0, 3);
                          receiver.flush();
                        }
                      }
                    }
                    return null;
                  });
      DdmlibDevice device = new DdmlibDevice(idevice);
      run(
          "new DdmlibDevice(IDevice).installApks(ImmutableList<Path>, InstallOptions)",
          () -> {
            device.installApks(
                ImmutableList.of(apk),
                InstallOptions.builder().setTimeout(Duration.ofSeconds(1)).build());
            return null;
          });
      run(
          "new DdmlibDevice(IDevice).push(ImmutableList<Path>, PushOptions)",
          () -> {
            device.push(
                ImmutableList.of(apk),
                PushOptions.builder()
                    .setDestinationPath("/sdcard/splits")
                    .setTimeout(Duration.ofSeconds(1))
                    .build());
            return null;
          });
      run(
          "new DdmlibDevice(IDevice).syncPackageToDevice(Path)",
          () -> device.syncPackageToDevice(apk));
      try (ZipFile asarZip = new ZipFile(sdkArchive.toFile());
          ZipFile sdkBundleZip = new ZipFile(sdkBundle.toFile());
          ZipFile modulesZip =
              BundleParser.getModulesZip(sdkBundleZip, dir.resolve("modules.resm"))) {
        run(
            "SdkAsar.buildFromZip(ZipFile, ZipFile, Path)",
            () -> SdkAsar.buildFromZip(asarZip, modulesZip, fs.getPath("/modules.resm")));
        run(
            "BundleParser.getModulesZip(ZipFile, Path)",
            () -> BundleParser.getModulesZip(sdkBundleZip, fs.getPath("/out/modules.resm")));
      }
      // The jar on Maven Central has no aapt2 in it, so extractAapt2 returns before the call. The
      // jar of the same release on GitHub has one; run.sh fetches it into extra/.
      URL allJar = Path.of("extra", "bundletool-all-1.18.3.jar").toUri().toURL();
      run(
          "new SdkToolsLocator().extractAapt2(Path), in bundletool-all-1.18.3.jar",
          () -> {
            try (URLClassLoader loader =
                new URLClassLoader(new URL[] {allJar}, ClassLoader.getPlatformClassLoader())) {
              Class<?> locator = loader.loadClass(SdkToolsLocator.class.getName());
              return locator
                  .getMethod("extractAapt2", Path.class)
                  .invoke(locator.getConstructor().newInstance(), fs.getPath("/out"));
            } catch (InvocationTargetException e) {
              throw (Exception) e.getCause();
            }
          });
      run("ZipUtils.openZipFile(Path)", () -> ZipUtils.openZipFile(aab));
      run("ResultUtils.readTableOfContents(Path)", () -> ResultUtils.readTableOfContents(apks));
      run(
          "ApkSizeUtils.getCompressedSizeByApkPaths(ImmutableList, Path)",
          () -> ApkSizeUtils.getCompressedSizeByApkPaths(ImmutableList.of(), apks));
      run(
          "FilePreconditions.checkDirectoryExistsAndEmpty(Path)",
          () -> {
            FilePreconditions.checkDirectoryExistsAndEmpty(emptyDir);
            return null;
          });
      run(
          "ApkTransparencyCheckUtils.checkTransparency(ImmutableList<Path>)",
          () -> ApkTransparencyCheckUtils.checkTransparency(ImmutableList.of(apk)));
      run(
          "new ApkBreakdownGenerator().calculateBreakdown(Path)",
          () -> new ApkBreakdownGenerator().calculateBreakdown(apk));
    }
  }

  private static XmlAttribute intAttribute(String name, int resourceId, int value) {
    return XmlAttribute.newBuilder()
        .setNamespaceUri(ANDROID_NS)
        .setName(name)
        .setResourceId(resourceId)
        .setValue(Integer.toString(value))
        .setCompiledItem(Item.newBuilder().setPrim(Primitive.newBuilder().setIntDecimalValue(value)))
        .build();
  }

  /**
   * A minimal compiled manifest: a package, a version code, SDK versions and an application
   * without code.
   */
  private static XmlNode manifest(String packageName) {
    XmlElement usesSdk =
        XmlElement.newBuilder()
            .setName("uses-sdk")
            .addAttribute(intAttribute("minSdkVersion", 0x0101020c, 34))
            .addAttribute(intAttribute("targetSdkVersion", 0x01010270, 34))
            .build();
    XmlElement application =
        XmlElement.newBuilder()
            .setName("application")
            .addAttribute(
                XmlAttribute.newBuilder()
                    .setNamespaceUri(ANDROID_NS)
                    .setName("hasCode")
                    .setResourceId(0x0101000c)
                    .setValue("false")
                    .setCompiledItem(
                        Item.newBuilder().setPrim(Primitive.newBuilder().setBooleanValue(false))))
            .build();
    return XmlNode.newBuilder()
        .setElement(
            XmlElement.newBuilder()
                .setName("manifest")
                .addNamespaceDeclaration(
                    XmlNamespace.newBuilder().setPrefix("android").setUri(ANDROID_NS))
                .addAttribute(XmlAttribute.newBuilder().setName("package").setValue(packageName))
                .addAttribute(intAttribute("versionCode", 0x0101021b, 1))
                .addChild(XmlNode.newBuilder().setElement(usesSdk))
                .addChild(XmlNode.newBuilder().setElement(application)))
        .build();
  }

  private static void writeZip(Path zip, String entry, byte[] content) throws Exception {
    try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip.toFile()))) {
      out.putNextEntry(new ZipEntry(entry));
      out.write(content);
      out.closeEntry();
    }
  }

  private static void run(String what, Callable<?> call) {
    try {
      System.out.println(what + ": no exception, result " + call.call());
    } catch (Throwable t) {
      // The exception, its causes, and the first frame that is not in the JDK: the caller of
      // Path.toFile().
      StringBuilder chain = new StringBuilder(t.toString());
      Throwable last = t;
      while (last.getCause() != null) {
        last = last.getCause();
        chain.append("\n    caused by ").append(last);
      }
      StackTraceElement at = null;
      for (StackTraceElement frame : last.getStackTrace()) {
        if (!frame.getClassName().startsWith("java.") && !frame.getClassName().startsWith("jdk.")) {
          at = frame;
          break;
        }
      }
      System.out.println(what + ": " + chain + "\n    at " + at);
    }
  }
}
