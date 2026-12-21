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

import cn.taketoday.blog.setting.SettingEnumerable;
import infra.lang.Enumerable;
import infra.util.Assert;

/**
 * 站点发信使用的 SMTP 加密方式。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/15
 */
public enum SmtpSecurity implements SettingEnumerable<String> {

  SSL("ssl", "smtp.security.implicit-tls"),

  STARTTLS("starttls", "smtp.security.starttls"),

  NONE("none", "smtp.security.none");

  private final String value;

  private final String messageId;

  SmtpSecurity(String value, String messageId) {
    this.value = value;
    this.messageId = messageId;
  }

  @Override
  public String getValue() {
    return value;
  }

  @Override
  public String getMessageId() {
    return messageId;
  }

  static SmtpSecurity fromValue(@Nullable String value) {
    SmtpSecurity smtpSecurity = Enumerable.of(SmtpSecurity.class, value);
    Assert.state(smtpSecurity != null, "Unsupported SMTP encryption setting");
    return smtpSecurity;
  }

}
