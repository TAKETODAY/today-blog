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

import java.time.ZoneId;
import java.util.Set;

import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import infra.stereotype.Component;

/**
 * 校验站点展示设置。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/17
 */
@Component
final class SiteDisplaySettingPolicy implements SettingPolicy {

  private static final Set<String> TIME_ZONES = ZoneId.getAvailableZoneIds();

  @Override
  public void validateValue(String name, @Nullable String value) {
    if (SettingService.SITE_TIME_ZONE.equalsIgnoreCase(name) && (value == null || !TIME_ZONES.contains(value))) {
      throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.site_timezone.invalid");
    }
  }
}
