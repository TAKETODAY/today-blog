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
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import cn.taketoday.blog.util.ReturnValue;
import cn.taketoday.blog.util.Status;
import infra.core.io.FileSystemResource;
import infra.core.io.Resource;
import infra.logging.Logger;
import infra.logging.LoggerFactory;
import infra.util.Assert;
import infra.util.FileSystemUtils;
import infra.util.StringUtils;
import infra.util.function.IOConsumer;

/**
 * 针对单个目录的文件操作。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/11/25
 */
public class RuntimeDirectory {

  public static final String ROOT_ENVIRONMENT = "TODAY_BLOG_RUNTIME_DIR";

  private static final Logger log = LoggerFactory.getLogger(RuntimeDirectory.class);

  private static final Path DATA_ROOT = resolveDataRoot();

  // 只绑定目录，供 CLI 查询目录状态。安装脚本负责设置部署环境下的所有者和权限。
  public static final RuntimeDirectory data = forDirectory("data", DirectoryAction.BIND);

  public static final RuntimeDirectory attachments = forDirectory("data/upload", DirectoryAction.BIND);

  public static final RuntimeDirectory databaseBackups = forDirectory("backups/db", DirectoryAction.BIND);

  public static final RuntimeDirectory backupJobs = forDirectory("backups/jobs", DirectoryAction.BIND);

  public static final RuntimeDirectory siteBackups = forDirectory("backups/site", DirectoryAction.BIND);

  public static final RuntimeDirectory upgradeState = forDirectory("upgrade", DirectoryAction.BIND);

  public static final RuntimeDirectory upgradePackages = forDirectory("upgrade/packages", DirectoryAction.BIND);

  public static final RuntimeDirectory logs = forDirectory("logs", DirectoryAction.BIND);

  public static final RuntimeDirectory temp = forDirectory("tmp", DirectoryAction.BIND);

  public static final RuntimeDirectory multipart = forDirectory("tmp/multipart", DirectoryAction.BIND);

  public static final RuntimeDirectory tempFiles = forDirectory("tmp/files", DirectoryAction.BIND);

  private final File directory;

  private final String name;

  RuntimeDirectory(File directory, String name) {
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

  public RuntimeDirectory subdirectory(String relative) {
    Path path = StoredPath.parse(relative);
    return new RuntimeDirectory(getPath().resolve(path).toFile(), relative);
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
    try {
      Files.createDirectories(file.toPath().getParent());
      consumer.acceptWithException(file);
    }
    catch (Throwable e) {
      log.error("file {} cannot be persist", path, e);
      return ReturnValue.failed(e);
    }
    return ReturnValue.ok(file);
  }

  public Status transferFrom(RuntimeDirectory fromDir, Locatable from, Locatable to) {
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

  public Status transferTo(Locatable from, RuntimeDirectory toDir, Locatable to) {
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
   * 返回数据根目录，供整目录运维和进程工作目录使用。
   */
  public static Path dataRootPath() {
    return DATA_ROOT;
  }

  private static Path resolveDataRoot() {
    String configured = System.getenv(ROOT_ENVIRONMENT);
    Path root = StringUtils.hasText(configured) ? Path.of(configured) : Path.of("/var/lib/today-blog");
    Assert.isTrue(root.isAbsolute(), ROOT_ENVIRONMENT + " 必须是绝对路径");
    return root.normalize();
  }

  /**
   * 在 {@code TODAY_BLOG_RUNTIME_DIR} 指定的运行时根目录下创建子目录并返回对应的文件操作。
   *
   * @param sub 规范化的相对目录路径
   * @return 指定目录的文件操作
   */
  public static RuntimeDirectory forDirectory(String sub) {
    return forDirectory(sub, DirectoryAction.CREATE);
  }

  public static RuntimeDirectory forDirectory(String sub, boolean cleanOnStartup) {
    return forDirectory(sub, cleanOnStartup ? DirectoryAction.CLEAN_AND_CREATE : DirectoryAction.CREATE);
  }

  private static RuntimeDirectory forDirectory(String sub, DirectoryAction action) {
    Assert.notNull(sub, "sub dir is required");
    File directory = DATA_ROOT.resolve(StoredPath.parse(sub)).toFile();
    RuntimeDirectory operations = new RuntimeDirectory(directory, sub);
    if (action == DirectoryAction.BIND) {
      return operations;
    }
    if (action == DirectoryAction.CLEAN_AND_CREATE && directory.exists()) {
      Assert.state(FileSystemUtils.deleteRecursively(directory), () -> "Directory: '" + directory + "' delete failed");
    }
    return createDirectory(operations);
  }

  /**
   * 服务启动时准备应用可写的附件与临时目录，支持未经过安装脚本的启动方式。
   */
  public static void initializeApplicationDirectories() {
    createDirectory(attachments);
    createDirectory(multipart);
    createDirectory(tempFiles);
  }

  private static RuntimeDirectory createDirectory(RuntimeDirectory operations) {
    try {
      Files.createDirectories(operations.getPath());
      return operations;
    }
    catch (IOException failure) {
      throw new UncheckedIOException("Failed to create directory " + operations.getPath(), failure);
    }
  }

  private enum DirectoryAction {
    BIND,
    CREATE,
    CLEAN_AND_CREATE
  }

}
