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

package cn.taketoday.blog.setting;

import org.jspecify.annotations.Nullable;

import cn.taketoday.blog.config.embedded.FrontendCacheSettings;
import cn.taketoday.blog.maintenance.upgrade.UpgradeSettingService;
import cn.taketoday.blog.passkey.PasskeySettings;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;

/**
 * 限制通用设置接口可修改的设置键。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/20
 */
public abstract class ConsoleSettingAccess {

  public static void requireGeneralSetting(@Nullable String name) {
    if (name == null || PasskeySettings.isManagedSetting(name)
            || UpgradeSettingService.isManagedSetting(name)
            || FrontendCacheSettings.isManagedSetting(name)) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
  }

}
