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

import java.util.Properties;

import cn.taketoday.blog.setting.Setting;
import cn.taketoday.blog.setting.SettingValueProvider;
import cn.taketoday.blog.setting.Settings;
import infra.mail.javamail.JavaMailSender;
import infra.mail.javamail.JavaMailSenderImpl;
import infra.stereotype.Component;

import static cn.taketoday.blog.setting.Setting.forBoolean;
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
public final class MailSettings extends Settings {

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

  public static final Setting<Boolean> AUTH = forBoolean(AUTH_KEY);

  public static final Setting<String> USERNAME = forString(USERNAME_KEY);

  public static final Setting<String> PASSWORD = forString(PASSWORD_KEY);

  public static final Setting<Integer> CONNECTION_TIMEOUT = forInteger(CONNECTION_TIMEOUT_KEY);

  public static final Setting<Integer> WRITE_TIMEOUT = forInteger(WRITE_TIMEOUT_KEY);

  public static final Setting<Integer> TIMEOUT = forInteger(TIMEOUT_KEY);

  public MailSettings(SettingValueProvider settings) {
    super(settings);
  }

  /**
   * 从同一批生效设置读取 SMTP 配置，未配置主机时返回 {@code null}。
   */
  public @Nullable Delivery delivery() {
    return settings.readConsistently(MailSettings::createDelivery);
  }

  private static @Nullable Delivery createDelivery(SettingValueProvider values) {
    String host = HOST.get(values);
    if (host == null) {
      return null;
    }
    host = host.strip();
    if (host.isEmpty()) {
      return null;
    }

    boolean auth = AUTH.required(values);
    SmtpSecurity security = SECURITY.required(values);
    String username = USERNAME.optional(values).orElse("").strip();
    String from = FROM.optional(values).orElse("").strip();
    int port = PORT.required(values);
    int connectionTimeout = CONNECTION_TIMEOUT.required(values);
    int writeTimeout = WRITE_TIMEOUT.required(values);
    int timeout = TIMEOUT.required(values);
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
      sender.setPassword(PASSWORD.required(values));
    }
    sender.setJavaMailProperties(properties);
    return new Delivery(sender, from.isEmpty() ? username : from);
  }

  public record Delivery(JavaMailSender sender, String from) {
  }

}
