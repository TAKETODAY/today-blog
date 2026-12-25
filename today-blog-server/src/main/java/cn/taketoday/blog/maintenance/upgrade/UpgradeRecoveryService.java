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

package cn.taketoday.blog.maintenance.upgrade;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.time.Instant;
import java.util.Properties;

import javax.sql.DataSource;

import cn.taketoday.blog.config.BlogEnvironment;
import cn.taketoday.blog.maintenance.MaintenanceStatus;
import cn.taketoday.blog.maintenance.ServerStatus;
import cn.taketoday.blog.updater.UpgradeFiles;
import infra.beans.factory.InitializingBean;
import infra.beans.factory.annotation.Autowired;
import infra.scheduling.annotation.Scheduled;
import infra.stereotype.Service;
import lombok.CustomLog;

/**
 * 升级器退出后的任务恢复与维护状态协调。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/23
 */
@Service
@CustomLog
public class UpgradeRecoveryService implements InitializingBean {

  private static final int DEFAULT_RETRY_AFTER_SECONDS = 120;

  private static final long STARTING_RECOVERY_DELAY_SECONDS = 30;

  private static final long RECOVERY_INTERVAL_MILLISECONDS = 10_000;

  private final UpgradeRecordService records;

  private final UpgradePackageService packages;

  private final ServerStatus serverStatus;

  private final UpgradeFiles files;

  private final DataSource dataSource;

  private final Path installRoot;

  private final @Nullable Path processRelease;

  @Autowired
  public UpgradeRecoveryService(UpgradeRecordService records, UpgradePackageService packages,
          ServerStatus serverStatus, UpgradeFiles files, DataSource dataSource) {
    this(records, packages, serverStatus, files, dataSource,
            BlogEnvironment.system().installDir(), BlogEnvironment.system().releaseDir());
  }

  UpgradeRecoveryService(UpgradeRecordService records, UpgradePackageService packages,
          ServerStatus serverStatus, UpgradeFiles files, DataSource dataSource,
          Path installRoot, @Nullable Path processRelease) {
    this.records = records;
    this.packages = packages;
    this.serverStatus = serverStatus;
    this.files = files;
    this.dataSource = dataSource;
    this.installRoot = installRoot.toAbsolutePath().normalize();
    this.processRelease = processRelease == null ? null : processRelease.toAbsolutePath().normalize();
  }

  @Override
  public void afterPropertiesSet() {
    try {
      if (records.running() == null) {
        restoreMaintenanceIfSafe(true);
      }
      else {
        enableUpgradeMaintenance();
      }
    }
    catch (Exception failure) {
      log.error("Cannot inspect interrupted upgrade during startup", failure);
    }
  }

  /**
   * 升级器进程退出后立即尝试恢复；若锁仍被占用，定时检查会在锁释放后再次处理。
   */
  public void updaterExited(long recordId, int exitCode, MaintenanceStatus previousMaintenance) {
    try {
      if (exitCode != 0) {
        log.warn("Updater for task {} exited with code {}", recordId, exitCode);
      }
      recover(recordId, previousMaintenance, exitCode);
    }
    catch (Exception failure) {
      log.error("Cannot recover updater exit for task " + recordId, failure);
    }
  }

  @Scheduled(initialDelay = STARTING_RECOVERY_DELAY_SECONDS * 1000, fixedDelay = RECOVERY_INTERVAL_MILLISECONDS)
  public void recoverInterrupted() {
    try {
      UpgradeRecordEntity record = records.running();
      if (record == null) {
        restoreMaintenanceIfSafe(false);
        return;
      }
      enableUpgradeMaintenance();
      if (waitForUpdaterStart(record)) {
        return;
      }
      recover(record.getId(), MaintenanceStatus.DISABLED, null);
    }
    catch (Exception failure) {
      log.error("Cannot recover interrupted upgrade", failure);
    }
  }

  private synchronized void recover(long recordId, MaintenanceStatus previousMaintenance,
          @Nullable Integer exitCode) {
    Path lockPath = installRoot.resolve("upgrade.lock");
    try {
      if (Files.notExists(lockPath, LinkOption.NOFOLLOW_LINKS)) {
        recoverLocked(recordId, previousMaintenance, exitCode);
        return;
      }
      try (FileChannel channel = FileChannel.open(lockPath, LinkOption.NOFOLLOW_LINKS, StandardOpenOption.READ);
              FileLock lock = channel.tryLock(0, 1, true)) {
        if (lock != null) {
          recoverLocked(recordId, previousMaintenance, exitCode);
        }
      }
    }
    catch (OverlappingFileLockException | IOException ignored) {
    }

  }

  private void recoverLocked(long recordId, MaintenanceStatus previousMaintenance, @Nullable Integer exitCode) {
    UpgradeRecordEntity record = records.find(recordId);
    if (!UpgradeRecordService.isRunning(record.getStatus())) {
      if (canResume(record)) {
        restoreMaintenance(previousMaintenance);
      }
      return;
    }
    UpgradeRecordEntity running = records.running();
    if (running != null && !running.getId().equals(recordId)) {
      return;
    }

    boolean safeToResume = false;
    try {
      ReleaseState state = releaseState();
      if (state.healthyBuild() == null) {
        if (healthCheckTimedOut(record)) {
          records.finished(recordId, UpgradeStatus.FAILED,
                  "升级器异常退出，无法确认 API 健康状态，需要人工处理");
          if (record.getStatus() == UpgradeStatus.STARTING) {
            packages.markReady(record.getPackageId());
          }
        }
        return;
      }
      String targetBuild = Long.toString(record.getPackageBuild());
      if (record.getStatus() != UpgradeStatus.ROLLING_BACK
              && targetBuild.equals(state.currentBuild()) && targetBuild.equals(state.healthyBuild())) {
        records.finished(recordId, UpgradeStatus.SUCCESS, successMessage(exitCode));
        safeToResume = true;
      }
      else if (record.getOldBuild() != null
              && Long.toString(record.getOldBuild()).equals(state.currentBuild())
              && Long.toString(record.getOldBuild()).equals(state.healthyBuild())) {
        if (record.getStatus() == UpgradeStatus.ROLLING_BACK) {
          records.finished(recordId, UpgradeStatus.ROLLED_BACK, "升级器中断，旧版本健康运行，已确认回滚完成");
          safeToResume = true;
        }
        else {
          records.finished(recordId, UpgradeStatus.FAILED, "升级器异常退出，当前仍为旧版本，请重新发起升级");
          if (record.getStatus() == UpgradeStatus.STARTING) {
            packages.markReady(record.getPackageId());
          }
          safeToResume = true;
        }
      }
      else if (record.getStatus() == UpgradeStatus.STARTING) {
        records.finished(recordId, UpgradeStatus.FAILED, "升级器未接管任务，请检查升级器命令和日志");
        packages.markReady(record.getPackageId());
        safeToResume = true;
      }
      else {
        records.finished(recordId, UpgradeStatus.FAILED,
                "升级器异常退出，当前发行版与健康状态不一致，需要人工处理");
      }
    }
    finally {
      if (safeToResume) {
        restoreMaintenance(previousMaintenance);
      }
    }
  }

  private ReleaseState releaseState() {
    return new ReleaseState(currentBuild(), healthyBuild());
  }

  private @Nullable String currentBuild() {
    try {
      Path releases = installRoot.resolve("releases").toRealPath();
      Path current = installRoot.resolve("current").toRealPath();
      if (!releases.equals(current.getParent())) {
        return null;
      }
      return readBuild(current);
    }
    catch (Exception ignored) {
      return null;
    }
  }

  private @Nullable String healthyBuild() {
    if (processRelease == null || !serverStatus.isReady()) {
      return null;
    }
    try (Connection connection = dataSource.getConnection()) {
      if (!connection.isValid(2)) {
        return null;
      }
      return readBuild(processRelease);
    }
    catch (Exception ignored) {
      return null;
    }
  }

  private String readBuild(Path release) throws Exception {
    Properties properties = files.read(release.resolve("release.properties"));
    return properties.getProperty("build");
  }

  private boolean waitForUpdaterStart(UpgradeRecordEntity record) {
    Instant createdAt = record.getCreatedAt();
    return record.getStatus() == UpgradeStatus.STARTING && createdAt != null
            && createdAt.isAfter(Instant.now().minusSeconds(STARTING_RECOVERY_DELAY_SECONDS));
  }

  private boolean healthCheckTimedOut(UpgradeRecordEntity record) {
    Instant startedAt = record.getStartedAt();
    Instant createdAt = startedAt == null ? record.getCreatedAt() : startedAt;
    if (createdAt == null) {
      return true;
    }
    long timeoutSeconds = Math.max(30, record.getHealthTimeoutSeconds());
    return !createdAt.plusSeconds(timeoutSeconds).isAfter(Instant.now());
  }

  private boolean canResume(UpgradeRecordEntity record) {
    if (record.getStatus() == UpgradeStatus.FAILED
            && record.getMessage() != null && record.getMessage().contains("人工处理")) {
      return false;
    }
    ReleaseState state = releaseState();
    if (state.healthyBuild() == null) {
      return false;
    }
    if (record.getStatus() == UpgradeStatus.SUCCESS) {
      return Long.toString(record.getPackageBuild()).equals(state.currentBuild())
              && state.currentBuild().equals(state.healthyBuild());
    }
    return record.getOldBuild() != null
            && Long.toString(record.getOldBuild()).equals(state.currentBuild())
            && state.currentBuild().equals(state.healthyBuild());
  }

  private static String successMessage(@Nullable Integer exitCode) {
    if (exitCode != null && exitCode != 0) {
      return "升级器异常退出，但当前发行版和健康状态已确认升级成功";
    }
    return "升级器退出，已根据当前发行版和健康状态确认升级成功";
  }

  private void enableUpgradeMaintenance() {
    MaintenanceStatus current = serverStatus.getMaintenanceStatus();
    if (!current.enabled()) {
      serverStatus.setMaintenanceStatus(new MaintenanceStatus(true, null,
              DEFAULT_RETRY_AFTER_SECONDS, MaintenanceStatus.Source.UPGRADE));
    }
  }

  private void restoreMaintenance(MaintenanceStatus previousMaintenance) {
    if (records.running() == null
            && serverStatus.getMaintenanceStatus().source() == MaintenanceStatus.Source.UPGRADE) {
      serverStatus.setMaintenanceStatus(previousMaintenance);
    }
  }

  private void restoreMaintenanceIfSafe(boolean startup) {
    var latest = records.findAll().stream().findFirst().orElse(null);
    if (latest == null || canResume(latest)) {
      if (serverStatus.getMaintenanceStatus().source() == MaintenanceStatus.Source.UPGRADE) {
        serverStatus.setMaintenanceStatus(MaintenanceStatus.DISABLED);
      }
      return;
    }
    if (startup && !serverStatus.getMaintenanceStatus().enabled()) {
      enableUpgradeMaintenance();
    }
  }

  private record ReleaseState(@Nullable String currentBuild, @Nullable String healthyBuild) {
  }

}
