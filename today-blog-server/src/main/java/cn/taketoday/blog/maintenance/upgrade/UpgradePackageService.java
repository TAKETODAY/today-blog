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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

import cn.taketoday.blog.file.RuntimeDirectory;
import cn.taketoday.blog.maintenance.MaintenanceProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.updater.UpgradePackage;
import infra.beans.factory.annotation.Autowired;
import infra.persistence.EntityManager;
import infra.persistence.PropertyUpdateStrategy;
import infra.stereotype.Service;
import infra.transaction.annotation.Transactional;
import lombok.CustomLog;

/**
 * 升级包的数据库记录与本地文件。
 *
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 4.0
 */
@Service
@CustomLog
public class UpgradePackageService {

  private final EntityManager entityManager;

  private final Path packageDirectory;

  @Autowired
  public UpgradePackageService(EntityManager entityManager) {
    this(entityManager, RuntimeDirectory.upgrade.getPath("packages"));
  }

  UpgradePackageService(EntityManager entityManager, Path packageDirectory) {
    this.entityManager = entityManager;
    this.packageDirectory = packageDirectory;
  }

  public List<UpgradePackageEntity> findAll() {
    return entityManager.find(UpgradePackageEntity.class).stream()
            .sorted(Comparator.comparing(UpgradePackageEntity::getCreatedAt).reversed())
            .toList();
  }

  public UpgradePackageEntity getById(long id) {
    UpgradePackageEntity entity = entityManager.findById(UpgradePackageEntity.class, id);
    if (entity == null) {
      throw new ProblemException(MaintenanceProblems.PACKAGE_NOT_FOUND);
    }
    return entity;
  }

  @Transactional
  public void create(UpgradePackageEntity entity) {
    UpgradePackage.storedPath(entity.getLocation());
    entityManager.persist(entity);
  }

  @Transactional
  public UpgradePackageEntity update(long id, String displayName, String note) {
    UpgradePackageEntity entity = getById(id);
    if (displayName != null) {
      if (displayName.isBlank() || displayName.length() > 255) {
        throw new ProblemException(MaintenanceProblems.PACKAGE_NAME_INVALID);
      }
      entity.setDisplayName(displayName);
    }
    if (note != null) {
      if (note.length() > 500) {
        throw new ProblemException(MaintenanceProblems.PACKAGE_NOTE_INVALID);
      }
      entity.setNote(note);
    }
    entityManager.updateById(entity);
    return entity;
  }

  @Transactional
  public void markConsumed(long id) {
    UpgradePackageEntity entity = getById(id);
    entity.setStatus(UpgradePackageStatus.CONSUMED);
    entity.setConsumedAt(Instant.now());
    entityManager.updateById(entity);
  }

  @Transactional
  public void markReady(long id) {
    UpgradePackageEntity entity = getById(id);
    entity.setStatus(UpgradePackageStatus.READY);
    entity.setConsumedAt(null);
    entityManager.updateById(entity, PropertyUpdateStrategy.always());
  }

  @Transactional
  public void delete(long id) {
    UpgradePackageEntity entity = getById(id);
    Path location = packageDirectory.resolve(UpgradePackage.storedPath(entity.getLocation()));
    entityManager.delete(UpgradePackageEntity.class, id);
    deleteFile(location);
  }

  private void deleteFile(Path location) {
    try {
      // 不跟随被替换的上传目录。
      if (Files.isSymbolicLink(location.getParent())) {
        throw new IOException("升级包目录不能是符号链接");
      }
      Files.deleteIfExists(location);
      Files.deleteIfExists(location.getParent());
    }
    catch (IOException failure) {
      log.error("升级包文件删除失败", failure);
      throw new ProblemException(MaintenanceProblems.PACKAGE_DELETE_FAILED);
    }
  }

}
