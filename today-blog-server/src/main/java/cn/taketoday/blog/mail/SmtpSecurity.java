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

package cn.taketoday.blog.mail;

import org.jspecify.annotations.Nullable;

import java.util.Locale;

import cn.taketoday.blog.setting.SettingEnumType;

/**
 * 站点发信使用的 SMTP 加密方式。
 *
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/15
 */
public enum SmtpSecurity implements SettingEnumType.Choice {

  SSL("ssl", "SSL/TLS", "SSL/TLS", "从连接开始即使用 TLS 加密。", "Use TLS from the start of the connection."),

  STARTTLS("starttls", "STARTTLS", "STARTTLS", "建立连接后必须升级为 TLS。", "Require the connection to upgrade to TLS."),

  NONE("none", "不加密", "No encryption", "以明文连接 SMTP 服务器。", "Connect to the SMTP server without encryption.");

  private final String value;

  private final SettingEnumType.Option chinese;

  private final SettingEnumType.Option english;

  SmtpSecurity(String value, String label, String englishLabel, String description, String englishDescription) {
    this.value = value;
    this.chinese = new SettingEnumType.Option(value, label, description);
    this.english = new SettingEnumType.Option(value, englishLabel, englishDescription);
  }

  @Override
  public String value() {
    return value;
  }

  @Override
  public SettingEnumType.Option option(Locale locale) {
    return "en".equals(locale.getLanguage()) ? english : chinese;
  }

  static SmtpSecurity fromValue(@Nullable String value) {
    for (SmtpSecurity security : values()) {
      if (security.value.equals(value)) {
        return security;
      }
    }
    throw new IllegalStateException("Unsupported SMTP encryption setting");
  }
}
