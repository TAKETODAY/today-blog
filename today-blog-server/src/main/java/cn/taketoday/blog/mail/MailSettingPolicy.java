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

import static cn.taketoday.blog.mail.MailSettings.AUTH_KEY;
import static cn.taketoday.blog.mail.MailSettings.HOST_KEY;
import static cn.taketoday.blog.mail.MailSettings.MAIL_FROM_KEY;
import static cn.taketoday.blog.mail.MailSettings.PASSWORD_KEY;
import static cn.taketoday.blog.mail.MailSettings.SECURITY_KEY;
import static cn.taketoday.blog.mail.MailSettings.USERNAME_KEY;

/**
 * 校验 SMTP 设置及认证要求。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/17
 */
@Component
public final class MailSettingPolicy implements SettingPolicy {

  private static final String PREFIX = "mail.smtp.";

  @Override
  public void validateValue(String name, @Nullable String value) {
    if (value == null) {
      return;
    }
    switch (name.toLowerCase(Locale.ROOT)) {
      case HOST_KEY -> {
        if (!value.strip().matches("[a-zA-Z0-9._:%\\[\\]-]{0,253}")) {
          throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.smtp.host_invalid");
        }
      }
      case MAIL_FROM_KEY -> {
        if (!validFrom(value.strip())) {
          throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.mail.from_invalid");
        }
      }
    }
  }

  @Override
  public void validateChanges(Set<String> names, Values proposed) {
    if (names.stream().noneMatch(name -> name.toLowerCase(Locale.ROOT).startsWith(PREFIX))) {
      return;
    }
    if (text(proposed::get, HOST_KEY).isBlank() || !Boolean.parseBoolean(proposed.get(AUTH_KEY))) {
      return;
    }
    if (text(proposed::get, USERNAME_KEY).isBlank() || !proposed.configured(PASSWORD_KEY)) {
      throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.smtp.credentials_required");
    }
    if (SmtpSecurity.fromValue(proposed.get(SECURITY_KEY)) == SmtpSecurity.NONE) {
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
