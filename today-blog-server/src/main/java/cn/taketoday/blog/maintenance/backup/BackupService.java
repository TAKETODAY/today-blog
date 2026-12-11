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

package cn.taketoday.blog.maintenance.backup;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import cn.taketoday.blog.backup.BackupOperations;
import cn.taketoday.blog.config.BlogEnvironment;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.updater.BackupJob;
import cn.taketoday.blog.updater.BackupType;
import cn.taketoday.blog.updater.DatabaseBackupArchive;
import infra.persistence.EntityManager;
import infra.persistence.Pageable;
import infra.persistence.annotation.EntityRef;
import infra.persistence.annotation.OrderByClause;
import infra.stereotype.Service;

/**
 * 系统备份查询。数据库保存备份元信息，{@code location} 指向本地文件。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/11/12
 */
@Service
public class BackupService {

  private static final int LIST_LIMIT = 500;

  private final EntityManager entityManager;

  private final DatabaseBackupArchive archives;

  private final BackupOperations operations;

  public BackupService(EntityManager entityManager, DatabaseBackupArchive archives, BackupOperations operations) {
    this.entityManager = entityManager;
    this.archives = archives;
    this.operations = operations;
  }

  public Map<String, Object> capabilities() {
    var readiness = BlogEnvironment.system().releaseDir() == null
            ? new BackupOperations.Readiness(false, Set.of(), false, "当前网站不是受管理的发行实例，不能提交后台备份。")
            : operations.readiness();
    return Map.of("create", readiness.ready(),
            "restore", false,
            "delete", false,
            "protect", false,
            "types", readiness.types(),
            "recommendedTypes", BackupType.recommended(),
            "offsite", readiness.offsite(),
            "reason", readiness.reason()
    );
  }

  public BackupJob submit(Set<BackupType> types, boolean offsite) {
    if (BlogEnvironment.system().releaseDir() == null) {
      throw new ProblemException(BackupProblems.EXECUTOR_UNAVAILABLE);
    }
    try {
      return operations.submit(types, offsite);
    }
    catch (IllegalArgumentException failure) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    catch (InterruptedException failure) {
      Thread.currentThread().interrupt();
      throw new ProblemException(BackupProblems.EXECUTOR_UNAVAILABLE);
    }
    catch (IOException failure) {
      throw new ProblemException(BackupProblems.EXECUTOR_UNAVAILABLE);
    }
  }

  public List<BackupOperations.JobView> jobs() {
    try {
      return operations.jobs();
    }
    catch (IOException | UnsupportedOperationException failure) {
      throw new ProblemException(BackupProblems.EXECUTOR_UNAVAILABLE);
    }
  }

  public List<BackupView> backups() {
    return entityManager.slice(Backup.class, new LatestBackups(), Pageable.of(1, LIST_LIMIT))
            .rows()
            .stream()
            .map(BackupView::from)
            .toList();
  }

  public BackupDetail backup(long id) {
    Backup record = requireBackup(id);
    return new BackupDetail(BackupView.from(record), record.getScope(),
            record.getRestoreVerifiedAt(), record.getLocation());
  }

  public Download download(long id) {
    Backup record = requireBackup(id);
    String location = record.getLocation();
    if (record.getStatus() != BackupStatus.AVAILABLE || location == null) {
      throw new ProblemException(BackupProblems.DOWNLOAD_UNAVAILABLE);
    }
    try {
      Path archive = archives.resolve(location);
      return new Download(archive, Files.size(archive));
    }
    catch (IOException | IllegalArgumentException ex) {
      throw new ProblemException(BackupProblems.DOWNLOAD_UNAVAILABLE);
    }
  }

  private Backup requireBackup(long id) {
    Backup record = entityManager.findById(Backup.class, id);
    if (record == null) {
      throw new ProblemException(BackupProblems.NOT_FOUND);
    }
    return record;
  }

  public void requireExecutor() {
    throw new ProblemException(BackupProblems.EXECUTOR_UNAVAILABLE);
  }

  /**
   * 最近备份：只声明排序，不产生 WHERE 条件。
   */
  @OrderByClause("created_at DESC, id DESC")
  @EntityRef(Backup.class)
  static class LatestBackups {

  }

  /**
   * 备份列表只展示结构化字段。
   */
  public record BackupView(
          Long id,
          String name,
          BackupStatus status,
          String version,
          String build,
          Instant createdAt,
          boolean protectedBackup,
          long totalBytes,
          String manifestSha256,
          Long sourceOperationId) {

    static BackupView from(Backup backup) {
      return new BackupView(
              backup.getId(),
              backup.getName(),
              backup.getStatus(),
              backup.getVersion(),
              backup.getBuild(),
              backup.getCreatedAt(),
              backup.isProtectedBackup(),
              backup.getTotalBytes(),
              backup.getManifestSha256(),
              backup.getSourceOperationId());
    }
  }

  /**
   * 备份详情补充覆盖范围、恢复验证记录和本地文件路径。
   */
  public record BackupDetail(BackupView backup, String scope, Instant restoreVerifiedAt, String location) {
  }

  public record Download(Path archive, long bytes) {
  }

}
