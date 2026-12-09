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

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import javax.sql.DataSource;

import cn.taketoday.blog.setting.Setting;
import cn.taketoday.blog.setting.SettingService;
import cn.taketoday.blog.updater.UpgradeOptions;
import cn.taketoday.blog.web.WebAPITest;
import infra.beans.factory.annotation.Autowired;
import infra.persistence.EntityManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * 升级包、升级记录和默认参数的持久化。
 *
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 4.0
 */
@WebAPITest
class UpgradePersistenceTests {

  @Autowired
  EntityManager entityManager;

  @Autowired
  UpgradeRecordService records;

  @Autowired
  UpgradeSettingService settings;

  @Autowired
  SettingService settingService;

  @Autowired
  DataSource dataSource;

  @TempDir
  Path temp;

  @Test
  void packageCrudKeepsFileInStepWithRecord() throws Exception {
    UpgradePackageService packages = new UpgradePackageService(entityManager, temp);
    String relativeLocation = "upload-id/package.zip";
    Path location = temp.resolve(relativeLocation);
    Files.createDirectories(location.getParent());
    Files.writeString(location, "zip");
    UpgradePackageEntity entity = packageEntity(relativeLocation);

    packages.create(entity);
    assertThat(packages.getById(entity.getId()).getDisplayName()).isEqualTo("测试包");
    assertThat(packages.getById(entity.getId()).getLocation()).isEqualTo(relativeLocation);

    packages.update(entity.getId(), "新名称", "备注");
    assertThat(packages.getById(entity.getId()).getDisplayName()).isEqualTo("新名称");
    assertThat(packages.getById(entity.getId()).getNote()).isEqualTo("备注");

    packages.markConsumed(entity.getId());
    assertThat(packages.getById(entity.getId()).getStatus()).isEqualTo(UpgradePackageStatus.CONSUMED);

    packages.delete(entity.getId());
    assertThat(entityManager.findById(UpgradePackageEntity.class, entity.getId())).isNull();
    assertThat(Files.exists(location)).isFalse();
  }

  @Test
  void rejectsAbsolutePackagePathsBeforePersisting() {
    UpgradePackageService packages = new UpgradePackageService(entityManager, temp);
    String absolute = temp.resolve("upload-id/package.zip").toString();
    UpgradePackageEntity entity = packageEntity(absolute);
    UpgradeRecordEntity record = recordEntity();
    record.setPackagePath(absolute);

    assertThatIllegalArgumentException().isThrownBy(() -> packages.create(entity));
    assertThatIllegalArgumentException().isThrownBy(() -> records.create(record));
  }

  @Test
  void recordsPackageSnapshotAndTaskStatus() {
    UpgradeRecordEntity record = recordEntity();
    records.create(record);
    assertThat(records.find(record.getId()).getStatus()).isEqualTo(UpgradeStatus.STARTING);
    assertThat(records.find(record.getId()).getPackagePath()).isEqualTo("upload-id/package.zip");
    assertThat(records.running().getId()).isEqualTo(record.getId());

    records.status(record.getId(), UpgradeStatus.INSTALLING, "准备新版本");
    assertThat(records.find(record.getId()).getStatus()).isEqualTo(UpgradeStatus.INSTALLING);

    records.failed(record.getId(), "失败");
    assertThat(records.find(record.getId()).getStatus()).isEqualTo(UpgradeStatus.FAILED);
    assertThat(records.find(record.getId()).getFinishedAt()).isNotNull();
    assertThat(records.running()).isNull();
  }

  @Test
  void upgradeDefaultsAreStoredAsPrivateSettings() {
    UpgradeOptions original = settings.get();
    var updated = new UpgradeOptions(false, 120, 30, "数据库设置");
    try {
      settings.save(updated);
      assertThat(settings.get()).isEqualTo(updated);
      var note = entityManager.findById(Setting.class, "maintenance.upgrade.note");
      assertThat(note.getValue()).isEqualTo(updated.note());
      assertThat(note.getOpen()).isFalse();
      assertThat(settingService.publicSettings().keySet()).noneMatch(UpgradeSettingService::isManagedSetting);
    }
    finally {
      settings.save(original);
    }
  }

  private UpgradePackageEntity packageEntity(String location) {
    UpgradePackageEntity entity = new UpgradePackageEntity();
    entity.setOriginalName("package.zip");
    entity.setDisplayName("测试包");
    entity.setStatus(UpgradePackageStatus.READY);
    entity.setVersion("3.5");
    entity.setBuild(10);
    entity.setFileSize(3);
    entity.setSha256("a".repeat(64));
    entity.setEntryCount(4);
    entity.setLocation(location);
    entity.setCreatedAt(Instant.parse("2026-11-14T00:00:00Z"));
    return entity;
  }

  private UpgradeRecordEntity recordEntity() {
    UpgradeRecordEntity entity = new UpgradeRecordEntity();
    entity.setPackageId(10L);
    entity.setPackageName("测试包");
    entity.setPackageVersion("3.5");
    entity.setPackageBuild(10);
    entity.setPackageSha256("a".repeat(64));
    entity.setPackagePath("upload-id/package.zip");
    entity.setStatus(UpgradeStatus.STARTING);
    entity.setBackupEnabled(true);
    entity.setBackupTimeoutSeconds(600);
    entity.setHealthTimeoutSeconds(90);
    entity.setCreatedAt(Instant.parse("2026-11-14T00:00:00Z"));
    return entity;
  }

}
