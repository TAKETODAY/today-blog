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

import java.util.List;
import java.util.Map;

import cn.taketoday.blog.mail.SmtpSecurity;

/**
 * 设置项定义可引用的业务枚举类型。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/15
 */
public final class SettingEnumType {

  private static final Map<String, List<? extends SettingEnumerable<String>>> TYPES = Map.of(
          "site-language", List.of(SiteLanguage.values()),
          "smtp-security", List.of(SmtpSecurity.values()));

  private SettingEnumType() {
  }

  /**
   * 按枚举声明顺序返回指定类型的选项。
   *
   * @param type 设置定义中的枚举类型
   * @return 不可修改的选项列表
   * @throws IllegalArgumentException 如果枚举类型未注册
   */
  public static List<? extends SettingEnumerable<String>> choices(String type) {
    List<? extends SettingEnumerable<String>> choices = TYPES.get(type);
    if (choices == null) {
      throw new IllegalArgumentException("Unknown setting enumType: " + type);
    }
    return choices;
  }

}
