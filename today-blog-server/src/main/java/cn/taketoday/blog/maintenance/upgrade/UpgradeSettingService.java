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

import java.util.List;

import cn.taketoday.blog.setting.Setting;
import cn.taketoday.blog.setting.SettingService;
import cn.taketoday.blog.updater.UpgradeOptions;
import infra.stereotype.Service;

/**
 * 保存在站点设置中的升级默认参数。
 *
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 4.0
 */
@Service
public class UpgradeSettingService {

  private static final String PREFIX = "maintenance.upgrade.";

  private static final String BACKUP_ENABLED = PREFIX + "backupEnabled";

  private static final String BACKUP_TIMEOUT = PREFIX + "backupTimeoutSeconds";

  private static final String HEALTH_TIMEOUT = PREFIX + "healthTimeoutSeconds";

  private static final String NOTE = PREFIX + "note";

  private final SettingService settingService;

  public UpgradeSettingService(SettingService settingService) {
    this.settingService = settingService;
  }

  public static boolean isManagedSetting(@Nullable String name) {
    return name != null && name.startsWith(PREFIX);
  }

  public UpgradeOptions get() {
    var snapshot = settingService.getSettingsMap();
    String backupEnabled = snapshot.get(BACKUP_ENABLED);
    if (!"true".equals(backupEnabled) && !"false".equals(backupEnabled)) {
      return UpgradeOptions.defaults();
    }
    try {
      return new UpgradeOptions(Boolean.parseBoolean(backupEnabled), Integer.parseInt(snapshot.get(BACKUP_TIMEOUT)),
              Integer.parseInt(snapshot.get(HEALTH_TIMEOUT)), snapshot.get(NOTE));
    }
    catch (IllegalArgumentException ignored) {
      return UpgradeOptions.defaults();
    }
  }

  public void save(UpgradeOptions settings) {
    settingService.update(List.of(
            privateSetting(BACKUP_ENABLED, Boolean.toString(settings.backupEnabled())),
            privateSetting(BACKUP_TIMEOUT, Integer.toString(settings.backupTimeoutSeconds())),
            privateSetting(HEALTH_TIMEOUT, Integer.toString(settings.healthTimeoutSeconds())),
            privateSetting(NOTE, settings.note())));
  }

  private static Setting privateSetting(String name, String value) {
    Setting setting = new Setting(name, value);
    setting.setOpen(false);
    return setting;
  }

}
