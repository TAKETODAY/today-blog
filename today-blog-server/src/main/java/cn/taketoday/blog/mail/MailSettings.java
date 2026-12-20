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

import java.util.Map;
import java.util.Properties;

import cn.taketoday.blog.setting.Setting;
import cn.taketoday.blog.setting.SettingService;
import infra.mail.javamail.JavaMailSender;
import infra.mail.javamail.JavaMailSenderImpl;
import infra.stereotype.Component;

import static cn.taketoday.blog.setting.Setting.forEnumeration;
import static cn.taketoday.blog.setting.Setting.forInteger;
import static cn.taketoday.blog.setting.Setting.forString;

/**
 * 读取设置并构造 SMTP 投递配置。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/14
 */
@Component
public final class MailSettings {

  public static final String MAIL_FROM_KEY = "mail.from";

  public static final String HOST_KEY = "mail.smtp.host";

  public static final String PORT_KEY = "mail.smtp.port";

  public static final String SECURITY_KEY = "mail.smtp.security";

  public static final String AUTH_KEY = "mail.smtp.auth";

  public static final String USERNAME_KEY = "mail.smtp.username";

  public static final String PASSWORD_KEY = "mail.smtp.password";

  public static final String CONNECTION_TIMEOUT_KEY = "mail.smtp.connectiontimeout";

  public static final String WRITE_TIMEOUT_KEY = "mail.smtp.writetimeout";

  public static final String TIMEOUT_KEY = "mail.smtp.timeout";

  public static final Setting<String> FROM = forString(MAIL_FROM_KEY);

  public static final Setting<String> HOST = forString(HOST_KEY);

  public static final Setting<Integer> PORT = forInteger(PORT_KEY);

  public static final Setting<SmtpSecurity> SECURITY = forEnumeration(SECURITY_KEY, SmtpSecurity.class);

  public static final Setting<String> AUTH = forString(AUTH_KEY);

  public static final Setting<String> USERNAME = forString(USERNAME_KEY);

  public static final Setting<String> PASSWORD = forString(PASSWORD_KEY);

  public static final Setting<Integer> CONNECTION_TIMEOUT = forInteger(CONNECTION_TIMEOUT_KEY);

  public static final Setting<Integer> WRITE_TIMEOUT = forInteger(WRITE_TIMEOUT_KEY);

  public static final Setting<Integer> TIMEOUT = forInteger(TIMEOUT_KEY);

  private final SettingService settings;

  public MailSettings(SettingService settings) {
    this.settings = settings;
  }

  /**
   * 直接读取指定的邮件设置属性。
   *
   * @param setting 设置属性
   * @param <T> 设置值类型
   * @return 转换后的设置值；未设置时返回 {@code null}
   */
  public <T extends @Nullable Object> T getValue(Setting<T> setting) {
    return setting.get(settings);
  }

  /**
   * 未设置 SMTP 主机时，继续使用部署提供的邮件配置。
   */
  public @Nullable Delivery delivery() {
    Map<String, String> values = settings.readCurrentValues();
    String host = text(values, HOST).strip();
    if (host.isEmpty()) {
      return null;
    }

    SmtpSecurity security = SECURITY.get(values::get);
    boolean auth = Boolean.parseBoolean(text(values, AUTH));
    String username = text(values, USERNAME).strip();
    String from = text(values, FROM).strip();
    int port = number(values, PORT);
    int connectionTimeout = number(values, CONNECTION_TIMEOUT);
    int writeTimeout = number(values, WRITE_TIMEOUT);
    int timeout = number(values, TIMEOUT);
    if (auth) {
      if (security == SmtpSecurity.NONE) {
        throw new IllegalStateException("SMTP 认证要求使用 TLS");
      }
      if (username.isBlank()) {
        throw new IllegalStateException("SMTP 认证需要用户名和密码");
      }
    }

    var properties = new Properties();
    properties.setProperty("mail.smtp.auth", Boolean.toString(auth));
    properties.setProperty("mail.smtp.ssl.enable", Boolean.toString(security == SmtpSecurity.SSL));
    properties.setProperty("mail.smtp.ssl.checkserveridentity", "true");
    properties.setProperty("mail.smtp.starttls.enable", Boolean.toString(security == SmtpSecurity.STARTTLS));
    properties.setProperty("mail.smtp.starttls.required", Boolean.toString(security == SmtpSecurity.STARTTLS));
    properties.setProperty("mail.smtp.connectiontimeout", Integer.toString(connectionTimeout));
    properties.setProperty("mail.smtp.writetimeout", Integer.toString(writeTimeout));
    properties.setProperty("mail.smtp.timeout", Integer.toString(timeout));

    var sender = new JavaMailSenderImpl();
    sender.setHost(host);
    sender.setPort(port);
    if (auth) {
      sender.setUsername(username);
      sender.setPassword(getValue(PASSWORD));
    }
    sender.setJavaMailProperties(properties);
    return new Delivery(sender, from.isEmpty() ? username : from);
  }

  private static String text(Map<String, String> values, Setting<String> property) {
    String value = property.get(values::get);
    return value == null ? "" : value;
  }

  private static int number(Map<String, String> values, Setting<Integer> property) {
    Integer value = property.get(values::get);
    if (value == null) {
      throw new IllegalStateException("缺少邮件设置: " + property.id());
    }
    return value;
  }

  public record Delivery(JavaMailSender sender, String from) {
  }

}
