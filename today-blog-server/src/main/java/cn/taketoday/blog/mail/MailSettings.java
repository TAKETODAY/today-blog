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
import cn.taketoday.blog.setting.SettingService;
import cn.taketoday.blog.setting.SettingSnapshot;
import infra.mail.javamail.JavaMailSender;
import infra.mail.javamail.JavaMailSenderImpl;
import infra.stereotype.Component;

/**
 * 从一次已提交的设置快照读取 SMTP 配置。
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

  public static final Setting<String> FROM = Setting.string(MAIL_FROM_KEY);

  public static final Setting<String> HOST = Setting.string(HOST_KEY);

  public static final Setting<Integer> PORT = Setting.integer(PORT_KEY);

  public static final Setting<String> SECURITY = Setting.string(SECURITY_KEY);

  public static final Setting<String> AUTH = Setting.string(AUTH_KEY);

  public static final Setting<String> USERNAME = Setting.string(USERNAME_KEY);

  public static final Setting<String> PASSWORD = Setting.string(PASSWORD_KEY);

  public static final Setting<Integer> CONNECTION_TIMEOUT = Setting.integer(CONNECTION_TIMEOUT_KEY);

  public static final Setting<Integer> WRITE_TIMEOUT = Setting.integer(WRITE_TIMEOUT_KEY);

  public static final Setting<Integer> TIMEOUT = Setting.integer(TIMEOUT_KEY);

  private final SettingService settings;

  public MailSettings(SettingService settings) {
    this.settings = settings;
  }

  /**
   * 直接读取当前生效的非敏感邮件设置值。
   *
   * @param name 设置键
   * @return 设置值；设置不存在或属于敏感设置时返回 {@code null}
   */
  public @Nullable String getValue(String name) {
    return settings.readSnapshot(PASSWORD_KEY).getValue(name);
  }

  /**
   * 直接读取指定的邮件设置属性。
   *
   * @param setting 设置属性
   * @param <T> 设置值类型
   * @return 转换后的设置值；未设置时返回 {@code null}
   */
  public <T extends @Nullable Object> T getValue(Setting<T> setting) {
    return setting.get(settings.readSnapshot(PASSWORD_KEY)::getValue);
  }

  /**
   * 未设置 SMTP 主机时，继续使用部署提供的邮件配置。
   */
  public @Nullable Delivery delivery() {
    SettingSnapshot snapshot = settings.readSnapshot(PASSWORD_KEY);
    String host = text(snapshot, HOST).strip();
    if (host.isEmpty()) {
      return null;
    }

    SmtpSecurity security = SmtpSecurity.fromValue(text(snapshot, SECURITY));
    boolean auth = Boolean.parseBoolean(text(snapshot, AUTH));
    String username = text(snapshot, USERNAME).strip();
    String from = text(snapshot, FROM).strip();
    int port = number(snapshot, PORT);
    int connectionTimeout = number(snapshot, CONNECTION_TIMEOUT);
    int writeTimeout = number(snapshot, WRITE_TIMEOUT);
    int timeout = number(snapshot, TIMEOUT);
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
      sender.setPassword(snapshot.secret());
    }
    sender.setJavaMailProperties(properties);
    return new Delivery(sender, from.isEmpty() ? username : from);
  }

  private static String text(SettingSnapshot snapshot, Setting<String> property) {
    String value = property.get(snapshot::getValue);
    return value == null ? "" : value;
  }

  private static int number(SettingSnapshot snapshot, Setting<Integer> property) {
    Integer value = property.get(snapshot::getValue);
    if (value == null) {
      throw new IllegalStateException("缺少邮件设置: " + property.id());
    }
    return value;
  }

  public record Delivery(JavaMailSender sender, String from) {
  }

}
