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

package cn.taketoday.blog.web.console;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

import cn.taketoday.blog.config.embedded.FrontendCacheSettings;
import cn.taketoday.blog.log.Logging;
import cn.taketoday.blog.maintenance.upgrade.UpgradeSettingService;
import cn.taketoday.blog.passkey.PasskeySettings;
import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.setting.SettingGroup;
import cn.taketoday.blog.setting.SettingService;
import cn.taketoday.blog.setting.SettingView;
import cn.taketoday.blog.web.interceptor.RequiresBlogger;
import infra.web.ServerHttpExchange;
import infra.web.annotation.GET;
import infra.web.annotation.PUT;
import infra.web.annotation.RequestBody;
import infra.web.annotation.RequestMapping;
import infra.web.annotation.RestController;
import infra.web.util.WebUtils;

/**
 * 博客系统设置控制台处理器。
 * <p>
 * 提供系统设置查询和更新，仅限博主访问。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 3.2 2025/1/11 22:09
 */
@RequiresBlogger
@RestController
@RequestMapping("/api/console/settings")
class SettingConsoleHttpHandler {

  private final SettingService settingService;

  public SettingConsoleHttpHandler(SettingService settingService) {
    this.settingService = settingService;
  }

  @GET
  public List<SettingView> items(@Nullable String name, @Nullable String group, ServerHttpExchange request) {
    return settingService.listSettings(name, group, WebUtils.resolveLocale(request));
  }

  @GET("/groups")
  public List<SettingGroup> groups() {
    return settingService.settingGroups();
  }

  @PUT
  @Logging(title = "更新系统设置", content = "更新: #{#setting.name}")
  public void update(@RequestBody SettingUpdate setting) {
    String name = setting.name();
    String value = setting.value();
    // 专用配置只能通过对应的设置接口修改。
    if (name == null || value == null || PasskeySettings.isManagedSetting(name)
            || UpgradeSettingService.isManagedSetting(name) || FrontendCacheSettings.isManagedSetting(name)) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    settingService.update(Map.of(name, value));
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record SettingUpdate(@Nullable String name, @Nullable String value) {
  }

}
