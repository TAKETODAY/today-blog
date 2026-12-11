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

package cn.taketoday.blog.web.http;

import java.util.Map;

import cn.taketoday.blog.setting.SettingService;
import infra.web.annotation.GET;
import infra.web.annotation.RequestMapping;
import infra.web.annotation.RestController;

/**
 * 博客公开设置 HTTP 处理器。
 * <p>
 * 提供访客可读取的设置项。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 2020-04-11 10:57
 */
@RestController
@RequestMapping("/api/settings")
class SettingHttpHandler {

  private final SettingService settingService;

  public SettingHttpHandler(SettingService settingService) {
    this.settingService = settingService;
  }

  /**
   * 获取公开设置项。
   *
   * @return 公开设置项的键值映射
   */
  @GET
  public Map<String, String> publicSettings() {
    return settingService.publicSettings();
  }

}
