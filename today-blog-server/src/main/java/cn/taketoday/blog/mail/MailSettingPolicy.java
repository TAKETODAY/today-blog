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

package cn.taketoday.blog.mail;

import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import cn.taketoday.blog.setting.SettingPolicy;
import infra.stereotype.Component;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

/**
 * 校验 SMTP 设置及认证要求。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/17
 */
@Component
public final class MailSettingPolicy implements SettingPolicy {

  private static final String PREFIX = "mail.smtp.";

  static final String HOST = PREFIX + "host";

  static final String PORT = PREFIX + "port";

  static final String CONNECTION_TIMEOUT = PREFIX + "connectiontimeout";

  static final String WRITE_TIMEOUT = PREFIX + "writetimeout";

  static final String TIMEOUT = PREFIX + "timeout";

  static final String SECURITY = PREFIX + "security";

  static final String AUTH = PREFIX + "auth";

  static final String USERNAME = PREFIX + "username";

  static final String PASSWORD = PREFIX + "password";

  static final String FROM = PREFIX + "from";

  @Override
  public void validateValue(String name, @Nullable String value) {
    if (value != null && !switch (name.toLowerCase(Locale.ROOT)) {
      case HOST -> value.strip().matches("[a-zA-Z0-9._:%\\[\\]-]{0,253}");
      case FROM -> validFrom(value.strip());
      default -> true;
    }) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
  }

  @Override
  public void validateChanges(Set<String> names, Values proposed) {
    if (names.stream().noneMatch(name -> name.toLowerCase(Locale.ROOT).startsWith(PREFIX))) {
      return;
    }
    if (text(proposed::value, HOST).isBlank() || !Boolean.parseBoolean(proposed.value(AUTH))) {
      return;
    }
    if (text(proposed::value, USERNAME).isBlank() || !proposed.configured(PASSWORD)) {
      throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.smtp.credentials_required");
    }
    if (SmtpSecurity.fromValue(proposed.value(SECURITY)) == SmtpSecurity.NONE) {
      throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.smtp.tls_required");
    }
  }

  static String text(Function<String, @Nullable String> values, String name) {
    String value = values.apply(name);
    return value == null ? "" : value;
  }

  private static boolean validFrom(String value) {
    if (value.isEmpty()) {
      return true;
    }
    try {
      new InternetAddress(value, true).validate();
      return true;
    }
    catch (AddressException ex) {
      return false;
    }
  }
}
