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

import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.Properties;

import cn.taketoday.blog.problem.CommonProblems;
import cn.taketoday.blog.problem.ProblemException;
import infra.mail.javamail.JavaMailSender;
import infra.mail.javamail.JavaMailSenderImpl;
import infra.stereotype.Component;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

/**
 * 从一次已提交的设置快照读取 SMTP 配置。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/14
 */
@Component
public final class MailSettings {

  private static final String PREFIX = "mail.smtp.";

  private static final String HOST = PREFIX + "host";

  private static final String PORT = PREFIX + "port";

  private static final String SECURITY = PREFIX + "security";

  private static final String AUTH = PREFIX + "auth";

  private static final String USERNAME = PREFIX + "username";

  private static final String PASSWORD = PREFIX + "password";

  private static final String FROM = PREFIX + "from";

  private final SettingService settings;

  public MailSettings(SettingService settings) {
    this.settings = settings;
  }

  /**
   * 未设置 SMTP 主机时，继续使用部署提供的邮件配置。
   */
  public @Nullable Delivery delivery() {
    var values = settings.storedValues(PREFIX);
    String host = values.getOrDefault(HOST, "").strip();
    if (host.isEmpty()) {
      return null;
    }

    String security = values.get(SECURITY);
    boolean auth = Boolean.parseBoolean(values.get(AUTH));
    String username = values.getOrDefault(USERNAME, "").strip();
    String password = values.getOrDefault(PASSWORD, "");
    String from = values.getOrDefault(FROM, "").strip();
    if (auth && !hasCredentials(username, password)) {
      throw new IllegalStateException("SMTP 认证需要用户名和密码");
    }

    var properties = new Properties();
    properties.setProperty("mail.smtp.auth", Boolean.toString(auth));
    properties.setProperty("mail.smtp.ssl.enable", Boolean.toString("ssl".equals(security)));
    properties.setProperty("mail.smtp.ssl.checkserveridentity", "true");
    properties.setProperty("mail.smtp.starttls.enable", Boolean.toString("starttls".equals(security)));
    properties.setProperty("mail.smtp.starttls.required", Boolean.toString("starttls".equals(security)));
    properties.setProperty("mail.smtp.connectiontimeout", "5000");
    properties.setProperty("mail.smtp.writetimeout", "5000");
    properties.setProperty("mail.smtp.timeout", "3000");

    var sender = new JavaMailSenderImpl();
    sender.setHost(host);
    sender.setPort(Integer.parseInt(values.get(PORT)));
    if (auth) {
      sender.setUsername(username);
      sender.setPassword(password);
    }
    sender.setJavaMailProperties(properties);
    return new Delivery(sender, from.isEmpty() ? username : from);
  }

  static boolean isPrivate(String name) {
    return name.toLowerCase(Locale.ROOT).startsWith(PREFIX);
  }

  static boolean isPassword(String name) {
    return PASSWORD.equalsIgnoreCase(name);
  }

  static void validate(Setting setting) {
    if (Boolean.TRUE.equals(setting.getOpen())) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
    String value = setting.getValue();
    if (value == null) {
      return;
    }
    boolean valid = switch (setting.getName().toLowerCase(Locale.ROOT)) {
      case HOST -> value.strip().matches("[a-zA-Z0-9._:%\\[\\]-]{0,253}");
      case PORT -> validPort(value);
      case SECURITY -> "ssl".equals(value) || "starttls".equals(value) || "none".equals(value);
      case AUTH -> "true".equals(value) || "false".equals(value);
      case FROM -> validFrom(value.strip());
      default -> true;
    };
    if (!valid) {
      throw new ProblemException(CommonProblems.INVALID_REQUEST);
    }
  }

  static void validateCredentials(Map<String, Setting> settings) {
    if (!value(settings, HOST).isBlank() && Boolean.parseBoolean(value(settings, AUTH))
            && !hasCredentials(value(settings, USERNAME), value(settings, PASSWORD))) {
      throw ProblemException.of(CommonProblems.INVALID_REQUEST, "setting.smtp.credentials_required");
    }
  }

  private static boolean hasCredentials(String username, String password) {
    return !username.isBlank() && !password.isEmpty();
  }

  private static String value(Map<String, Setting> settings, String name) {
    Setting setting = settings.get(name);
    return setting == null || setting.getValue() == null ? "" : setting.getValue();
  }

  private static boolean validPort(String value) {
    try {
      int port = Integer.parseInt(value);
      return port >= 1 && port <= 65535;
    }
    catch (NumberFormatException ex) {
      return false;
    }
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

  public record Delivery(JavaMailSender sender, String from) {
  }

}
