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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.time.Instant;
import java.util.Properties;

import javax.sql.DataSource;

import cn.taketoday.blog.maintenance.MaintenanceStatus;
import cn.taketoday.blog.maintenance.ServerStatus;
import cn.taketoday.blog.updater.UpgradeFiles;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 升级器异常退出后的任务恢复。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/23
 */
class UpgradeRecoveryTests {

  private final UpgradeFiles files = new UpgradeFiles();

  @TempDir
  Path temp;

  @Test
  void finishesInterruptedTaskWhenOldReleaseIsHealthy() throws Exception {
    Path old = release("old", 1);
    Files.createSymbolicLink(temp.resolve("current"), old);
    UpgradeRecordEntity record = record(UpgradeStatus.INSTALLING);
    UpgradeRecordService records = mock(UpgradeRecordService.class);
    when(records.find(1L)).thenReturn(record);
    when(records.running()).thenReturn(record, null);
    ServerStatus serverStatus = serverStatus(MaintenanceStatus.Source.UPGRADE);
    UpgradeRecoveryService recovery = recovery(records, serverStatus, old);

    recovery.updaterExited(1L, 1, MaintenanceStatus.DISABLED);

    verify(records).finished(eq(1L), eq(UpgradeStatus.FAILED),
            eq("升级器异常退出，当前仍为旧版本，请重新发起升级"));
    verify(serverStatus).setMaintenanceStatus(MaintenanceStatus.DISABLED);
  }

  @Test
  void confirmsSuccessfulReleaseWhenUpdaterExitedAfterHealthCheck() throws Exception {
    Path target = release("target", 2);
    Files.createSymbolicLink(temp.resolve("current"), target);
    UpgradeRecordEntity record = record(UpgradeStatus.HEALTH_CHECKING);
    UpgradeRecordService records = mock(UpgradeRecordService.class);
    when(records.find(1L)).thenReturn(record);
    when(records.running()).thenReturn(null);
    ServerStatus serverStatus = serverStatus(MaintenanceStatus.Source.UPGRADE);
    UpgradeRecoveryService recovery = recovery(records, serverStatus, target);

    recovery.updaterExited(1L, 1, MaintenanceStatus.DISABLED);

    verify(records).finished(eq(1L), eq(UpgradeStatus.SUCCESS),
            eq("升级器异常退出，但当前发行版和健康状态已确认升级成功"));
    verify(serverStatus).setMaintenanceStatus(MaintenanceStatus.DISABLED);
  }

  @Test
  void doesNotRecoverWhileUpgradeLockIsHeld() throws Exception {
    Path old = release("old", 1);
    Files.createSymbolicLink(temp.resolve("current"), old);
    UpgradeRecordEntity record = record(UpgradeStatus.INSTALLING);
    UpgradeRecordService records = mock(UpgradeRecordService.class);
    when(records.find(1L)).thenReturn(record);
    ServerStatus serverStatus = serverStatus(MaintenanceStatus.Source.UPGRADE);
    UpgradeRecoveryService recovery = recovery(records, serverStatus, old);
    Path lockPath = temp.resolve("upgrade.lock");

    try (FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            FileLock ignored = channel.lock()) {
      recovery.updaterExited(1L, 1, MaintenanceStatus.DISABLED);
    }

    verify(records, never()).finished(any(Long.class), any(UpgradeStatus.class), any(String.class));
    verify(serverStatus, never()).setMaintenanceStatus(MaintenanceStatus.DISABLED);
  }

  @Test
  void marksMismatchedReleaseForManualIntervention() throws Exception {
    Path old = release("old", 1);
    Path target = release("target", 2);
    Files.createSymbolicLink(temp.resolve("current"), target);
    UpgradeRecordEntity record = record(UpgradeStatus.RESTARTING);
    UpgradeRecordService records = mock(UpgradeRecordService.class);
    when(records.find(1L)).thenReturn(record);
    when(records.running()).thenReturn(null);
    ServerStatus serverStatus = serverStatus(MaintenanceStatus.Source.UPGRADE);
    UpgradeRecoveryService recovery = recovery(records, serverStatus, old);

    recovery.updaterExited(1L, 1, MaintenanceStatus.DISABLED);

    verify(records).finished(eq(1L), eq(UpgradeStatus.FAILED),
            eq("升级器异常退出，当前发行版与健康状态不一致，需要人工处理"));
    verify(serverStatus, never()).setMaintenanceStatus(MaintenanceStatus.DISABLED);
  }

  @Test
  void marksUnhealthyInterruptedTaskAfterHealthTimeout() throws Exception {
    Path old = release("old", 1);
    Files.createSymbolicLink(temp.resolve("current"), old);
    UpgradeRecordEntity record = record(UpgradeStatus.RESTARTING);
    record.setStartedAt(Instant.now().minusSeconds(60));
    record.setHealthTimeoutSeconds(30);
    UpgradeRecordService records = mock(UpgradeRecordService.class);
    when(records.find(1L)).thenReturn(record);
    when(records.running()).thenReturn(record, null);
    ServerStatus serverStatus = serverStatus(MaintenanceStatus.Source.UPGRADE);
    when(serverStatus.isReady()).thenReturn(false);
    UpgradeRecoveryService recovery = recovery(records, serverStatus, old);

    recovery.recoverInterrupted();

    verify(records).finished(eq(1L), eq(UpgradeStatus.FAILED),
            eq("升级器异常退出，无法确认 API 健康状态，需要人工处理"));
    verify(serverStatus, never()).setMaintenanceStatus(MaintenanceStatus.DISABLED);
  }

  @Test
  void keepsMaintenanceForManualFailureAfterTheTaskStopsRunning() throws Exception {
    Path old = release("old", 1);
    Path target = release("target", 2);
    Files.createSymbolicLink(temp.resolve("current"), target);
    UpgradeRecordEntity record = record(UpgradeStatus.FAILED);
    record.setMessage("升级器异常退出，当前发行版与健康状态不一致，需要人工处理");
    UpgradeRecordService records = mock(UpgradeRecordService.class);
    when(records.running()).thenReturn(null);
    when(records.findAll()).thenReturn(java.util.List.of(record));
    ServerStatus serverStatus = serverStatus(MaintenanceStatus.Source.UPGRADE);
    UpgradeRecoveryService recovery = recovery(records, serverStatus, old);

    recovery.recoverInterrupted();

    verify(serverStatus, never()).setMaintenanceStatus(MaintenanceStatus.DISABLED);
  }

  private UpgradeRecoveryService recovery(UpgradeRecordService records, ServerStatus serverStatus,
          Path processRelease) throws Exception {
    DataSource dataSource = mock(DataSource.class);
    Connection connection = mock(Connection.class);
    when(connection.isValid(2)).thenReturn(true);
    when(dataSource.getConnection()).thenReturn(connection);
    return new UpgradeRecoveryService(records, mock(UpgradePackageService.class), serverStatus,
            files, dataSource, temp, processRelease);
  }

  private ServerStatus serverStatus(MaintenanceStatus.Source source) {
    ServerStatus serverStatus = mock(ServerStatus.class);
    when(serverStatus.getMaintenanceStatus()).thenReturn(
            new MaintenanceStatus(true, null, 120, source));
    when(serverStatus.isReady()).thenReturn(true);
    return serverStatus;
  }

  private UpgradeRecordEntity record(UpgradeStatus status) {
    UpgradeRecordEntity record = new UpgradeRecordEntity();
    record.setId(1L);
    record.setPackageId(10L);
    record.setPackageBuild(2);
    record.setOldBuild(1L);
    record.setPackagePath("upload-id/package.zip");
    record.setStatus(status);
    record.setCreatedAt(Instant.now().minusSeconds(60));
    return record;
  }

  private Path release(String name, long build) throws Exception {
    Path release = Files.createDirectories(temp.resolve("releases").resolve(name));
    Properties properties = new Properties();
    properties.setProperty("build", Long.toString(build));
    files.write(release.resolve("release.properties"), properties);
    return release;
  }

}
