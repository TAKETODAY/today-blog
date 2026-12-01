/*
 * Copyright 2017 - 2026 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see [https://www.gnu.org/licenses/]
 */

package cn.taketoday.blog.file;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;

import cn.taketoday.blog.util.ReturnValue;
import cn.taketoday.blog.util.Status;
import infra.core.io.FileSystemResource;
import infra.core.io.Resource;
import infra.logging.Logger;
import infra.logging.LoggerFactory;
import infra.util.Assert;
import infra.util.FileSystemUtils;
import infra.util.StringUtils;
import infra.util.SystemPropertyUtils;
import infra.util.function.IOConsumer;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/11/25
 */
public class FileOperations {

  private static final Logger log = LoggerFactory.getLogger(FileOperations.class);

  private static volatile Layout layout = Layout.fromEnvironment();

  public static final FileOperations attachments = new FileOperations(layout.uploads().toFile(), "upload");

  public static final FileOperations tempFile = new FileOperations(layout.data().resolve("temp").toFile(), "temp");

  private volatile File directory;

  private final String name;

  FileOperations(File directory, String name) {
    this.directory = directory;
    this.name = name;
  }

  public String getName() {
    return name;
  }

  public Path getPath() {
    return directory.toPath();
  }

  public Path getPath(Locatable locatable) {
    return getPath(locatable.getLocation());
  }

  public Path getPath(String path) {
    return Path.of(directory.getPath(), path);
  }

  public File getFile() {
    return directory;
  }

  public File getLocalFile(Locatable locatable) {
    return getLocalFile(locatable.getLocation());
  }

  public File getLocalFile(String path) {
    Assert.notNull(path, "Path is required");
    return new File(directory, path);
  }

  public Resource getResource(Locatable locatable) {
    return getResource(locatable.getLocation());
  }

  public Resource getResource(String location) {
    return new FileSystemResource(getLocalFile(location));
  }

  public ReturnValue<File> persistOutputStream(Locatable locatable, IOConsumer<OutputStream> consumer) {
    return persistOutputStream(locatable.getLocation(), consumer);
  }

  public ReturnValue<File> persistOutputStream(String path, IOConsumer<OutputStream> consumer) {
    return persist(path, (File file) -> {
      try (OutputStream outputStream = new FileOutputStream(file)) {
        consumer.acceptWithException(outputStream);
      }
    });
  }

  public ReturnValue<File> persist(Locatable locatable, IOConsumer<File> consumer) {
    return persist(locatable.getLocation(), consumer);
  }

  public ReturnValue<File> persist(String path, IOConsumer<File> consumer) {
    File file = new File(directory, path);
    File parentFile = file.getParentFile();
    if (!parentFile.exists()) {
      if (!parentFile.mkdirs()) {
        return ReturnValue.failed(new IOException("Failed to create directory " + parentFile.getAbsolutePath()));
      }
    }

    try {
      consumer.acceptWithException(file);
    }
    catch (Throwable e) {
      log.error("file {} cannot be persist", path, e);
      return ReturnValue.failed(e);
    }
    return ReturnValue.ok(file);
  }

  public Status transferFrom(FileOperations fromDir, Locatable from, Locatable to) {
    return transferTo(fromDir.getPath(from), to);
  }

  public ReturnValue<Void> transferFrom(File from, File to) {
    try (FileChannel channel = FileChannel.open(from.toPath(), StandardOpenOption.READ);
            FileChannel toChannel = FileChannel.open(to.toPath(), StandardOpenOption.WRITE)) {

      toChannel.truncate(from.length());
      toChannel.transferFrom(channel, 0, channel.size());
      return ReturnValue.ok(null);
    }
    catch (IOException e) {
      return ReturnValue.failed(e);
    }
  }

  public Status transferTo(Locatable from, Locatable to) {
    return transferTo(getPath(from), to);
  }

  public Status transferTo(Locatable from, FileOperations toDir, Locatable to) {
    return toDir.transferFrom(this, from, to);
  }

  public Status transferTo(File from, Locatable to) {
    return transferTo(from.toPath(), to);
  }

  public Status transferTo(Path from, Locatable to) {
    return Status.forStatus(persistOutputStream(to, (OutputStream stream) -> {
      try (InputStream inputStream = Files.newInputStream(from)) {
        inputStream.transferTo(stream);
      }
    }).isSuccess());
  }

  public Status delete(Locatable locatable) {
    return delete(locatable.getLocation());
  }

  public Status delete(String path) {
    Assert.notNull(path, "Path is required");
    File localFile = getLocalFile(path);
    if (localFile.exists()) {
      return Status.forStatus(localFile.delete());
    }
    return Status.ok();
  }

  // Static Factory Methods

  /**
   * for sub directory
   *
   * @param sub Directory
   * @return Directory operations
   */
  public static FileOperations forDirectory(String sub) {
    return forDirectory(sub, false);
  }

  public static FileOperations forDirectory(String sub, boolean cleanOnStartup) {
    Assert.notNull(sub, "sub dir is required");
    Path path = "upload".equals(sub) ? layout.uploads() : layout.data().resolve(StoredPath.parse(sub));
    File directory = path.toFile();
    if (cleanOnStartup && directory.exists()) {
      Assert.state(FileSystemUtils.deleteRecursively(directory), () -> "Directory: '" + directory + "' delete failed");
    }
    if (!directory.exists()) {
      Assert.state(directory.mkdirs(), () -> "Directory: '" + directory + "' create failed");
    }
    return new FileOperations(directory, sub);
  }

  public static FileOperations forTempFiles() {
    return tempFile;
  }

  /**
   * 设置当前进程使用的运行时目录布局。
   *
   * @param configured 运行时目录布局
   */
  public static void configure(Layout configured) {
    Assert.notNull(configured, "layout is required");
    layout = configured;
    attachments.directory = configured.uploads().toFile();
    tempFile.directory = configured.data().resolve("temp").toFile();
  }

  /**
   * 获取当前进程的运行时目录布局。读取布局不会创建或清理目录。
   */
  public static Layout layout() {
    return layout;
  }

  /**
   * API 和 CLI 共用的运行时数据目录布局。
   */
  public static final class Layout {

    public static final String ROOT_ENVIRONMENT = "BLOG_DATA_ROOT";

    public static final Path DEFAULT_ROOT = Path.of("/var/lib/today-blog");

    private final Path root;

    private final Path attachmentData;

    public Layout(Path root) {
      this(root, null);
    }

    private Layout(Path root, Path attachmentData) {
      if (root == null || !root.isAbsolute()) {
        throw new IllegalArgumentException("运行时数据根目录必须是绝对路径");
      }
      this.root = root.normalize();
      this.attachmentData = attachmentData == null ? data() : attachmentData.toAbsolutePath().normalize();
    }

    public static Layout fromEnvironment() {
      Path defaultRoot = System.getProperty("infra.profiles.active", "").contains("prod")
              ? DEFAULT_ROOT : Path.of(System.getProperty("user.home"), "today-blog");
      return fromEnvironment(System.getenv(), defaultRoot, System.getProperty("today-blog.data.path"));
    }

    public static Layout fromEnvironment(Map<String, String> environment) {
      return fromEnvironment(environment, DEFAULT_ROOT);
    }

    public static Layout fromEnvironment(Map<String, String> environment, Path defaultRoot) {
      return fromEnvironment(environment, defaultRoot, null);
    }

    public static Layout fromEnvironment(Map<String, String> environment, Path defaultRoot, String dataProperty) {
      String configured = environment.get(ROOT_ENVIRONMENT);
      Path root = configured == null || configured.isBlank() ? defaultRoot : Path.of(configured.trim());
      String data = environment.get("TODAY_BLOG_DATA");
      if (!StringUtils.hasText(data) && StringUtils.hasText(dataProperty)) {
        data = SystemPropertyUtils.resolvePlaceholders(dataProperty, true);
      }
      return new Layout(root, StringUtils.hasText(data) ? Path.of(data) : null);
    }

    public Path root() {
      return root;
    }

    public Path data() {
      return root.resolve("data");
    }

    public Path attachmentData() {
      return attachmentData;
    }

    public Path uploads() {
      return attachmentData.resolve("upload");
    }

    public Path backups() {
      return root.resolve("backups").resolve("db");
    }

    public Path upgrade() {
      return root.resolve("upgrade");
    }

    public Path packages() {
      return upgrade().resolve("packages");
    }

    public Path resolvePackage(String location) {
      Path path = StoredPath.parse(location);
      if (path.getNameCount() != 2 || !path.getFileName().toString().equals("package.zip")) {
        throw new IllegalArgumentException("升级包必须位于上传目录内");
      }
      return packages().resolve(path);
    }

    public Path logs() {
      return root.resolve("logs");
    }

    public Path tmp() {
      return root.resolve("tmp");
    }

    public Path multipart() {
      return tmp().resolve("multipart");
    }

    /**
     * 按显示顺序返回受统一数据根目录管理的目录。
     */
    public Map<Path, String> directories() {
      Map<Path, String> directories = new LinkedHashMap<>();
      directories.put(data(), "业务数据");
      directories.put(backups(), "数据库备份");
      directories.put(upgrade(), "升级状态");
      directories.put(packages(), "升级包");
      directories.put(logs(), "API 日志");
      directories.put(tmp(), "临时文件");
      directories.put(multipart(), "上传临时文件");
      return directories;
    }

    public void ensureDirectories() throws IOException {
      for (Path directory : directories().keySet()) {
        Files.createDirectories(directory);
      }
    }

    public String relative(Path path) {
      Path normalized = path.toAbsolutePath().normalize();
      if (!normalized.startsWith(root)) {
        return normalized.toString();
      }
      return normalized.equals(root) ? "." : root.relativize(normalized).toString();
    }

  }

}
