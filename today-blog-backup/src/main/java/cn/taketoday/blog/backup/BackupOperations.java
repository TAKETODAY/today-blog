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

package cn.taketoday.blog.backup;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import cn.taketoday.blog.file.RuntimeDirectory;
import cn.taketoday.blog.updater.BackupJob;
import cn.taketoday.blog.updater.BackupType;
import cn.taketoday.blog.updater.UpgradeFiles;

/**
 * 独立备份任务的就绪检查、提交和状态记录，供网站和运维 CLI 共用。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/07
 */
public final class BackupOperations {

  private final UpgradeFiles files;

  private final SiteBackup.Trust trust;

  private final Path serviceManager;

  private final Path dataRoot;

  private final Path policy;

  private final Path submit;

  private final Path sudo;

  private final Path directory;

  public BackupOperations(UpgradeFiles files) {
    this(files, files::verifyTrusted, Path.of("/etc/today-blog/service-manager"), Path.of("/etc/today-blog/data-root"),
            BackupJob.POLICY, Path.of("/usr/local/lib/today-blog/backup-submit"), Path.of("/usr/bin/sudo"),
            RuntimeDirectory.backups.getPath("jobs"));
  }

  BackupOperations(UpgradeFiles files, SiteBackup.Trust trust, Path serviceManager, Path dataRoot, Path policy, Path submit,
          Path sudo, Path directory) {
    this.files = files;
    this.trust = trust;
    this.serviceManager = serviceManager;
    this.dataRoot = dataRoot;
    this.policy = policy;
    this.submit = submit;
    this.sudo = sudo;
    this.directory = directory;
  }

  public Readiness readiness() {
    try {
      if (!Files.isRegularFile(serviceManager, LinkOption.NOFOLLOW_LINKS)) {
        return Readiness.unavailable("未安装备份运维入口：缺少服务管理配置。");
      }
      trust.verify(serviceManager, false);
      if (!"systemd".equals(Files.readString(serviceManager).strip())) {
        return Readiness.unavailable("部署未使用 systemd，无法提交后台备份。");
      }
      if (Files.notExists(policy, LinkOption.NOFOLLOW_LINKS)) {
        return Readiness.unavailable("未开启后台备份：请配置 backup-console.properties。");
      }
      if (!Files.isRegularFile(submit, LinkOption.NOFOLLOW_LINKS) || !Files.isExecutable(submit)
              || !Files.isExecutable(sudo)) {
        return Readiness.unavailable("备份任务提交入口未安装或不可执行。");
      }
      trust.verify(submit, false);
      if (!Files.isRegularFile(dataRoot, LinkOption.NOFOLLOW_LINKS)) {
        return Readiness.unavailable("备份运维入口缺少运行时目录配置。");
      }
      trust.verify(dataRoot, false);
      if (!Path.of(Files.readString(dataRoot).strip()).resolve("backups/jobs").equals(directory)) {
        return Readiness.unavailable("当前运行时目录与备份执行器配置不一致。");
      }
      if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS) || !Files.isReadable(directory)
              || !Files.isExecutable(directory)) {
        return Readiness.unavailable("备份任务目录未就绪或不可访问。");
      }
      trust.verify(directory, false);
      return readPolicy();
    }
    catch (IllegalArgumentException failure) {
      return Readiness.unavailable("后台备份策略无效：请检查允许的备份模块和异地上传开关。");
    }
    catch (IOException | UnsupportedOperationException failure) {
      return Readiness.unavailable("备份运维配置或目录不可读取，或不符合所有权和权限要求。");
    }
  }

  public BackupJob submit(Set<BackupType> types, boolean offsite) throws IOException, InterruptedException {
    Readiness readiness = readiness();
    if (!readiness.ready()) {
      throw new IOException(readiness.reason());
    }
    if (!readiness.permits(types, offsite)) {
      throw new IllegalArgumentException("备份范围未获得运维授权");
    }
    BackupJob job = BackupJob.create(types, offsite);
    Process process = new ProcessBuilder(sudo.toString(), "-n", "--", submit.toString(), job.encode())
            .redirectInput(Path.of("/dev/null").toFile()).redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start();
    try {
      if (!process.waitFor(10, TimeUnit.SECONDS) || process.exitValue() != 0) {
        throw new IOException("无法提交备份任务，请检查执行器状态。");
      }
      return job;
    }
    finally {
      if (process.isAlive()) {
        process.destroyForcibly();
      }
    }
  }

  public void execute(BackupJob job, Capture capture) throws Exception {
    trust.verify(directory, false);
    Path status = directory.resolve(job.id() + ".properties");
    trust.verify(status, false);
    if (!Files.isRegularFile(status, LinkOption.NOFOLLOW_LINKS)) {
      throw new IOException("备份任务记录必须是普通文件");
    }
    Properties record = files.read(status);
    if (!"STARTING".equals(record.getProperty("status")) || !job.id().equals(record.getProperty("id"))
            || !BackupType.encode(job.types()).equals(record.getProperty("types"))
            || !Boolean.toString(job.offsite()).equals(record.getProperty("offsite"))) {
      throw new IOException("备份任务与提交记录不匹配");
    }
    record.setProperty("status", "CREATING");
    files.write(status, record);
    try {
      if (!readPolicy().permits(job.types(), job.offsite())) {
        throw new IOException("备份范围未获得运维授权");
      }
      recordArchive(record, capture.create(job));
      record.setProperty("status", "AVAILABLE");
    }
    catch (SiteBackup.OffsiteUploadFailed failure) {
      record.setProperty("status", "OFFSITE_FAILED");
      recordArchive(record, failure.archive());
      throw failure;
    }
    catch (Exception failure) {
      record.setProperty("status", "FAILED");
      throw failure;
    }
    finally {
      record.setProperty("completedAt", Instant.now().toString());
      files.write(status, record);
    }
  }

  public List<JobView> jobs() throws IOException {
    if (Files.notExists(directory, LinkOption.NOFOLLOW_LINKS)) {
      return List.of();
    }
    trust.verify(directory, false);
    try (var paths = Files.list(directory)) {
      return paths.filter(path -> path.getFileName().toString().matches("[0-9a-f]{32}\\.properties"))
              .map(this::readJob).filter(Objects::nonNull)
              .sorted(Comparator.comparing(JobView::createdAt).reversed()).limit(500).toList();
    }
  }

  private Readiness readPolicy() throws IOException {
    trust.verify(policy, false);
    if (!Files.isRegularFile(policy, LinkOption.NOFOLLOW_LINKS)) {
      throw new IOException("后台备份策略必须是普通文件");
    }
    Properties settings = files.read(policy);
    String offsite = settings.getProperty("offsite", "false");
    if (!"true".equals(offsite) && !"false".equals(offsite)) {
      throw new IllegalArgumentException("异地上传开关无效");
    }
    return new Readiness(true, BackupType.parse(settings.getProperty("types", "")), "true".equals(offsite), "");
  }

  private JobView readJob(Path path) {
    try {
      trust.verify(path, false);
      if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
        return null;
      }
      Properties record = files.read(path);
      Instant created = Instant.parse(record.getProperty("createdAt"));
      String status = record.getProperty("status");
      Instant now = Instant.now();
      if (("STARTING".equals(status) && created.plusSeconds(120).isBefore(now))
              || ("CREATING".equals(status) && created.plusSeconds(18120).isBefore(now))) {
        status = "MAINTENANCE_REQUIRED";
      }
      return new JobView(record.getProperty("id"), record.getProperty("types"), status, created,
              record.getProperty("completedAt"), Boolean.parseBoolean(record.getProperty("offsite")),
              record.getProperty("archive"), Long.parseLong(record.getProperty("bytes", "0")));
    }
    catch (IOException | RuntimeException failure) {
      return null;
    }
  }

  private static void recordArchive(Properties record, Path archive) throws IOException {
    long bytes = Files.size(archive);
    record.setProperty("archive", archive.getFileName().toString());
    record.setProperty("bytes", Long.toString(bytes));
  }

  public record Readiness(boolean ready, Set<BackupType> types, boolean offsite, String reason) {

    public Readiness {
      types = Set.copyOf(types);
    }

    private static Readiness unavailable(String reason) {
      return new Readiness(false, Set.of(), false, reason);
    }

    private boolean permits(Set<BackupType> requested, boolean uploadOffsite) {
      return requested != null && !requested.isEmpty() && (!uploadOffsite || offsite)
              && requested.stream().allMatch(type -> type != null && types.contains(type));
    }
  }

  public record JobView(String id, String types, String status, Instant createdAt, String completedAt,
          boolean offsite, String archive, long bytes) {
  }

  @FunctionalInterface
  public interface Capture {

    Path create(BackupJob job) throws Exception;
  }

}
