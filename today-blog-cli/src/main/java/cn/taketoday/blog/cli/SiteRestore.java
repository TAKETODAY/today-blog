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

package cn.taketoday.blog.cli;

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;

import cn.taketoday.blog.backup.SiteBackup;
import cn.taketoday.blog.updater.BackupType;
import cn.taketoday.blog.updater.UpgradeFiles;
import cn.taketoday.blog.updater.UpgradePackage;

/**
 * 校验并还原加密站点备份。恢复文件仅发布到显式指定的新目录。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/07
 */
final class SiteRestore {

  private static final String USAGE = """
          用法: today-blog restore-site <归档.tar.gz.age> --identity <私钥文件> --sha256 <可信密文摘要>
                   --output <新目录> [--types <模块列表或 all>] [--age <可执行文件>]
                   [--mysql-defaults <目标实例凭据文件> --yes [--mysql <可执行文件>]]
          默认还原归档实际包含的全部模块，不覆盖现有目录。仅显式指定 MySQL 凭据和 --yes 才导入数据库。
          """;

  private static final Path DEV_NULL = Path.of("/dev/null");

  private static final String DATABASE = "database.sql.gz";

  private static final String MANIFEST = "manifest.properties";

  private static final String CHECKSUMS = "SHA256SUMS";

  private final UpgradeFiles files;

  private final UpgradePackage packages;

  SiteRestore(UpgradeFiles files, UpgradePackage packages) {
    this.files = files;
    this.packages = packages;
  }

  void run(String[] args) throws Exception {
    if (args.length == 2 && args[1].equals("--help")) {
      System.out.print(USAGE);
      return;
    }
    Options options = Options.parse(args);
    Set<BackupType> restored = restore(options);
    System.out.println("已还原模块: " + BackupType.encode(restored));
    System.out.println("恢复文件目录: " + options.output());
    if (options.mysqlDefaults() != null) {
      System.out.println("数据库已导入显式指定的实例");
    }
  }

  private Set<BackupType> restore(Options options) throws Exception {
    Path output = options.output();
    requireNewOutput(output);
    Path stage = Files.createTempDirectory(output.getParent(), ".restore-work-");
    try {
      Path ciphertext = stage.resolve("backup.age");
      copyVerifiedArchive(options.archive(), ciphertext, options.sha256());
      Path tar = stage.resolve("site.tar.gz");
      run(List.of(options.age(), "--decrypt", "--identity", options.identity().toString(),
              "--output", tar.toString(), "--", ciphertext.toString()), DEV_NULL, "解密站点备份失败");
      Files.delete(ciphertext);

      Path payload = stage.resolve("site");
      extract(tar, payload);
      Files.delete(tar);
      Path checksums = stage.resolve(CHECKSUMS);
      SiteBackup.writeChecksums(payload, checksums);
      if (!Files.isRegularFile(payload.resolve(CHECKSUMS)) || Files.mismatch(checksums, payload.resolve(CHECKSUMS)) != -1) {
        throw new IOException("站点备份文件与 SHA256SUMS 不符");
      }
      if (!Files.isRegularFile(payload.resolve(MANIFEST))) {
        throw new IOException("站点备份缺少清单");
      }
      Properties manifest = files.read(payload.resolve(MANIFEST));
      Set<BackupType> available = availableTypes(manifest);
      Set<BackupType> selected = options.types() == null ? available : options.types();
      if (!available.containsAll(selected)) {
        throw new IOException("归档不包含请求的全部模块；可用模块: " + BackupType.encode(available));
      }
      if (options.mysqlDefaults() != null && !selected.contains(BackupType.DATABASE)) {
        throw new IOException("导入数据库必须选择 DATABASE 模块");
      }

      Path result = Files.createDirectory(stage.resolve("result"), PosixFilePermissions.asFileAttribute(
              PosixFilePermissions.fromString("rwx------")));
      restoreFiles(payload, result, manifest, selected);
      manifest.setProperty("types", BackupType.encode(selected));
      manifest.setProperty("siteScope", selected.containsAll(BackupType.recommended()) ? "full-local-site" : "partial");
      manifest.setProperty("oss", selected.contains(BackupType.OSS) ? "export" : "none");
      files.write(result.resolve(MANIFEST), manifest);
      SiteBackup.writeChecksums(result, result.resolve(CHECKSUMS));

      Path sql = stage.resolve("database.sql");
      if (selected.contains(BackupType.DATABASE)) {
        validateDatabase(result.resolve(DATABASE), options.mysqlDefaults() == null ? null : sql);
      }
      publish(result, output);
      if (options.mysqlDefaults() != null) {
        run(List.of(options.mysql(), "--defaults-file=" + options.mysqlDefaults(), "--binary-mode", "--local-infile=0",
                "--skip-force"), sql, "数据库导入失败；目标实例可能已部分写入，恢复文件保留在 " + output);
      }
      return selected;
    }
    finally {
      deleteTree(stage);
    }
  }

  private static void requireNewOutput(Path output) throws IOException {
    if (!Files.notExists(output, LinkOption.NOFOLLOW_LINKS)) {
      throw new IOException("恢复输出目录必须尚不存在: " + output);
    }
    if (!Files.isDirectory(output.getParent())) {
      throw new IOException("恢复输出的父目录不存在: " + output.getParent());
    }
  }

  private static void publish(Path result, Path output) throws IOException {
    // 先独占目录名，避免 ATOMIC_MOVE 覆盖已有的空目录。
    Files.createDirectory(output, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    try {
      Files.move(result, output, StandardCopyOption.ATOMIC_MOVE);
    }
    catch (IOException failure) {
      try {
        Files.delete(output);
      }
      catch (IOException cleanup) {
        failure.addSuppressed(cleanup);
      }
      throw failure;
    }
  }

  private static void copyVerifiedArchive(Path source, Path destination, String expected) throws Exception {
    var digest = MessageDigest.getInstance("SHA-256");
    try (var input = new DigestInputStream(Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS), digest)) {
      Files.copy(input, destination);
    }
    if (!HexFormat.of().formatHex(digest.digest()).equalsIgnoreCase(expected)) {
      throw new IOException("加密备份的 SHA-256 与给定摘要不符");
    }
  }

  private static void extract(Path archive, Path payload) throws IOException {
    Path parent = payload.getParent();
    var seen = new HashSet<Path>();
    try (var gzip = new GZIPInputStream(Files.newInputStream(archive)); var tar = new TarArchiveInputStream(gzip)) {
      for (var entry = tar.getNextEntry(); entry != null; entry = tar.getNextEntry()) {
        String name = entry.getName();
        if (entry.isDirectory() && name.endsWith("/")) {
          name = name.substring(0, name.length() - 1);
        }
        Path relative;
        try {
          relative = Path.of(name);
        }
        catch (IllegalArgumentException invalid) {
          throw new IOException("归档条目路径无效", invalid);
        }
        Path target = parent.resolve(relative);
        if (relative.isAbsolute() || !name.equals(relative.normalize().toString()) || !target.startsWith(payload)
                || !seen.add(target) || !entry.isCheckSumOK() || entry.isSparse() || !tar.canReadEntryData(entry)) {
          throw new IOException("归档条目无效: " + name);
        }
        switch (entry.getLinkFlag()) {
          case TarConstants.LF_DIR -> Files.createDirectories(target);
          case TarConstants.LF_NORMAL, TarConstants.LF_OLDNORM -> {
            if (target.equals(payload)) {
              throw new IOException("归档根条目必须是目录");
            }
            Files.createDirectories(target.getParent());
            Files.copy(tar, target);
          }
          default -> throw new IOException("归档中不允许链接或特殊文件: " + name);
        }
      }
      gzip.transferTo(OutputStream.nullOutputStream());
    }
  }

  private static Set<BackupType> availableTypes(Properties manifest) throws IOException {
    if (!"1".equals(manifest.getProperty("format"))) {
      throw new IOException("不支持的站点备份格式");
    }
    try {
      return BackupType.parse(manifest.getProperty("types", ""));
    }
    catch (IllegalArgumentException invalid) {
      throw new IOException("站点备份的模块清单无效", invalid);
    }
  }

  private void restoreFiles(Path payload, Path result, Properties manifest, Set<BackupType> types) throws Exception {
    for (BackupType type : types) {
      switch (type) {
        case DATABASE -> move(payload, result, DATABASE, false);
        case ATTACHMENTS -> move(payload, result, "files/upload", true);
        case LOGS -> {
          requireEntry(payload.resolve("logs/journal.log"), false);
          move(payload, result, "logs", true);
        }
        case RELEASE -> {
          requireEntry(payload.resolve("artifacts/install-server.sh"), false);
          requireEntry(payload.resolve("artifacts/cli.jar"), false);
          Path zip = payload.resolve("artifacts/release.zip");
          requireEntry(zip, false);
          var release = packages.verify(zip);
          if (!release.version().equals(manifest.getProperty("version"))
                  || !Long.toString(release.build()).equals(manifest.getProperty("build"))) {
            throw new IOException("发布工件与站点备份清单的版本不一致");
          }
          move(payload, result, "artifacts", true);
        }
        case OSS -> {
          Path inventory = payload.resolve("oss/inventory.json");
          requireEntry(inventory, false);
          if (Files.size(inventory) == 0) {
            throw new IOException("备份的 OSS 对象清单为空");
          }
          move(payload, result, "oss", true);
        }
        case CONFIGURATION -> {
          if (!manifest.containsKey("source.app-config") || !manifest.containsKey("source.proxy-config")) {
            throw new IOException("备份缺少必要的配置文件记录");
          }
        }
        case WEBSITE -> {
          // 网站文件和配置文件共用 files/，按清单标签分别还原。
        }
      }
    }
    for (String key : manifest.stringPropertyNames()) {
      if (key.startsWith("source.")) {
        String label = key.substring("source.".length());
        if (!label.matches("[a-z0-9][a-z0-9_-]*")) {
          throw new IOException("站点备份包含无效的文件标签: " + key);
        }
        BackupType type = SiteBackup.fileSourceType(key);
        if (!types.contains(type)) {
          manifest.remove(key);
        }
        else if (type != BackupType.ATTACHMENTS) {
          Path source = payload.resolve("files").resolve(label);
          if (!Files.exists(source)) {
            throw new IOException("站点备份缺少文件: " + source.getFileName());
          }
          Path target = Files.createDirectories(result.resolve("files")).resolve(label);
          Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        }
      }
    }
  }

  private static void requireEntry(Path source, boolean directory) throws IOException {
    if (directory ? !Files.isDirectory(source) : !Files.isRegularFile(source)) {
      throw new IOException("站点备份缺少模块内容: " + source.getFileName());
    }
  }

  private static void move(Path payload, Path result, String name, boolean directory) throws IOException {
    Path source = payload.resolve(name);
    requireEntry(source, directory);
    Path target = result.resolve(name);
    Files.createDirectories(target.getParent());
    Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
  }

  private static void validateDatabase(Path gzip, Path sql) throws IOException {
    try (var input = new GZIPInputStream(Files.newInputStream(gzip));
            var output = sql == null ? OutputStream.nullOutputStream() : Files.newOutputStream(sql)) {
      if (input.transferTo(output) == 0) {
        throw new IOException("数据库备份为空");
      }
    }
  }

  private static void run(List<String> command, Path input, String error) throws Exception {
    Process process = new ProcessBuilder(command).redirectInput(input.toFile())
            .redirectOutput(ProcessBuilder.Redirect.INHERIT).redirectError(ProcessBuilder.Redirect.INHERIT).start();
    try {
      if (!process.waitFor(3600, TimeUnit.SECONDS) || process.exitValue() != 0) {
        throw new IOException(error);
      }
    }
    finally {
      if (process.isAlive()) {
        process.destroyForcibly();
        process.waitFor();
      }
    }
  }

  private static void deleteTree(Path directory) throws IOException {
    try (var paths = Files.walk(directory)) {
      for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
        Files.delete(path);
      }
    }
  }

  private record Options(Path archive, Path identity, String sha256, Path output, Set<BackupType> types, String age,
          Path mysqlDefaults, String mysql) {

    static Options parse(String[] args) throws IOException {
      if (args.length < 2 || args[1].startsWith("--")) {
        throw new IllegalArgumentException(USAGE);
      }
      var values = new HashMap<String, String>();
      boolean confirmImport = false;
      for (int i = 2; i < args.length; i++) {
        String flag = args[i];
        if (flag.equals("--yes") && !confirmImport) {
          confirmImport = true;
        }
        else if (Set.of("--identity", "--sha256", "--output", "--types", "--age", "--mysql-defaults", "--mysql").contains(flag)
                && i + 1 < args.length && !args[i + 1].startsWith("--") && !args[i + 1].isBlank()
                && !values.containsKey(flag)) {
          values.put(flag, args[++i]);
        }
        else {
          throw new IllegalArgumentException("恢复参数无效或重复: " + flag);
        }
      }
      String sha256 = values.getOrDefault("--sha256", "");
      if (!sha256.matches("[0-9a-fA-F]{64}") || !values.containsKey("--identity") || !values.containsKey("--output")) {
        throw new IllegalArgumentException(USAGE);
      }
      boolean importDatabase = values.containsKey("--mysql-defaults");
      if (confirmImport != importDatabase || (!importDatabase && values.containsKey("--mysql"))) {
        throw new IllegalArgumentException("导入数据库必须同时指定 --mysql-defaults 和 --yes");
      }
      String types = values.getOrDefault("--types", "all");
      return new Options(inputFile(args[1]), inputFile(values.get("--identity")), sha256,
              Path.of(values.get("--output")).toAbsolutePath().normalize(),
              "all".equals(types) ? null : BackupType.parse(types), values.getOrDefault("--age", "age"),
              importDatabase ? inputFile(values.get("--mysql-defaults")) : null, values.getOrDefault("--mysql", "mysql"));
    }

    private static Path inputFile(String value) throws IOException {
      Path path = Path.of(value).toAbsolutePath().normalize();
      if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
        throw new IOException("恢复输入必须是已存在的普通文件: " + path);
      }
      return path;
    }
  }
}
