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

package cn.taketoday.blog.setting;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import cn.taketoday.blog.mail.SmtpSecurity;

/**
 * 设置项定义可引用的业务枚举类型。
 *
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/15
 */
public final class SettingEnumType {

  private static final Map<String, List<? extends Choice>> TYPES = Map.of(
          "site-language", List.of(SiteLanguage.values()),
          "smtp-security", List.of(SmtpSecurity.values()));

  private SettingEnumType() {
  }

  static List<? extends Choice> choices(String type) {
    List<? extends Choice> choices = TYPES.get(type);
    if (choices == null) {
      throw new IllegalArgumentException("Unknown setting enumType: " + type);
    }
    return choices;
  }

  public interface Choice {

    String value();

    Option option(Locale locale);
  }

  public record Option(String value, String label, String description) {
  }
}
