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
 * along with this program.  If not, see [https://www.gnu.org/licenses/]
 */

package cn.taketoday.blog.backup;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Properties;
import java.util.Set;

import cn.taketoday.blog.updater.BackupJob;
import cn.taketoday.blog.updater.BackupType;
import cn.taketoday.blog.updater.UpgradeFiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证共用的备份就绪检查和任务状态。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/07
 */
class BackupOperationsTests {

  private final UpgradeFiles files = new UpgradeFiles();

  @TempDir
  Path temp;

  @Test
  void distinguishesMissingPolicyFromUnsupportedServiceManager() throws Exception {
    BackupOperations operations = operations();
    assertThat(operations.readiness().reason()).contains("服务管理配置");
    Path mode = Files.writeString(temp.resolve("service-manager"), "direct\n");
    assertThat(operations.readiness().reason()).contains("未使用 systemd");
    Files.writeString(mode, "systemd\n");
    assertThat(operations.readiness().reason()).contains("backup-console.properties");
    Files.writeString(temp.resolve("backup-console.properties"), "types=DATABASE\n");
    assertThat(operations.readiness().reason()).contains("提交入口");
  }

  @Test
  void reportsConfiguredModulesAndSubmitsOnlyAuthorizedRequests() throws Exception {
    Files.writeString(temp.resolve("service-manager"), "systemd\n");
    Path dataRoot = Files.writeString(temp.resolve("data-root"), temp.resolve("other").toString());
    Files.createDirectories(temp.resolve("backups/jobs"));
    Files.writeString(temp.resolve("backup-console.properties"), "types=DATABASE,LOGS\noffsite=false\n");
    executable("backup-submit", "printf '%s\\n' \"$1\" > \"$(dirname \"$0\")/submitted\"\n");
    executable("sudo", "[ \"$1\" = -n ] && [ \"$2\" = -- ] || exit 2\nshift 2\nexec \"$@\"\n");
    BackupOperations operations = operations();
    assertThat(operations.readiness().reason()).contains("运行时目录与备份执行器配置不一致");

    Files.writeString(dataRoot, temp.toString());
    var readiness = operations.readiness();
    assertThat(readiness.ready()).isTrue();
    assertThat(readiness.types()).containsExactlyInAnyOrder(BackupType.DATABASE, BackupType.LOGS);
    assertThat(readiness.offsite()).isFalse();

    assertThatThrownBy(() -> operations.submit(Set.of(BackupType.OSS), false)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> operations.submit(Set.of(BackupType.DATABASE), true)).isInstanceOf(IllegalArgumentException.class);
    assertThat(temp.resolve("submitted")).doesNotExist();
    BackupJob job = operations.submit(Set.of(BackupType.LOGS), false);
    assertThat(temp.resolve("submitted")).hasContent(job.encode());
  }

  @Test
  void executesAuthorizedJobAndPublishesResultForTheOtherCaller() throws Exception {
    BackupOperations operations = operations();
    BackupJob job = BackupJob.create(Set.of(BackupType.DATABASE), false);
    writeJob(job);
    Files.writeString(temp.resolve("backup-console.properties"), "types=DATABASE\n");
    Path archive = Files.writeString(temp.resolve("site-test.tar.gz.age"), "archive");
    operations.execute(job, requested -> {
      assertThat(requested).isEqualTo(job);
      assertThat(operations.jobs()).singleElement().extracting(BackupOperations.JobView::status).isEqualTo("CREATING");
      return archive;
    });
    assertThat(operations().jobs()).singleElement().satisfies(result -> {
      assertThat(result.id()).isEqualTo(job.id());
      assertThat(result.status()).isEqualTo("AVAILABLE");
      assertThat(result.archive()).isEqualTo("site-test.tar.gz.age");
      assertThat(result.bytes()).isEqualTo(Files.size(archive));
      assertThat(result.completedAt()).isNotNull();
    });
  }

  @Test
  void rechecksPolicyBeforeExecutingASubmittedJob() throws Exception {
    BackupOperations operations = operations();
    BackupJob job = BackupJob.create(Set.of(BackupType.DATABASE), true);
    writeJob(job);
    Files.writeString(temp.resolve("backup-console.properties"), "types=DATABASE\noffsite=false\n");
    assertThatThrownBy(() -> operations.execute(job, requested -> {
      throw new AssertionError("不应执行已撤销授权的任务");
    })).isInstanceOf(IOException.class).hasMessageContaining("未获得运维授权");
    assertThat(operations.jobs()).singleElement().extracting(BackupOperations.JobView::status).isEqualTo("FAILED");
  }

  private BackupOperations operations() {
    return new BackupOperations(files, (path, secret) -> {
      assertThat(path).exists();
    }, temp.resolve("service-manager"), temp.resolve("data-root"), temp.resolve("backup-console.properties"),
            temp.resolve("backup-submit"), temp.resolve("sudo"), temp.resolve("backups/jobs"));
  }

  private void executable(String name, String script) throws IOException {
    Path file = Files.writeString(temp.resolve(name), "#!/bin/sh\n" + script);
    assertThat(file.toFile().setExecutable(true)).isTrue();
  }

  private void writeJob(BackupJob job) throws IOException {
    var record = new Properties();
    record.setProperty("id", job.id());
    record.setProperty("types", BackupType.encode(job.types()));
    record.setProperty("offsite", Boolean.toString(job.offsite()));
    record.setProperty("createdAt", Instant.now().toString());
    record.setProperty("status", "STARTING");
    files.write(temp.resolve("backups/jobs").resolve(job.id() + ".properties"), record);
  }

}
