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

import java.util.Properties;

import infra.mail.javamail.JavaMailSender;
import infra.mail.javamail.JavaMailSenderImpl;
import infra.stereotype.Component;

import static cn.taketoday.blog.setting.MailSettingPolicy.AUTH;
import static cn.taketoday.blog.setting.MailSettingPolicy.FROM;
import static cn.taketoday.blog.setting.MailSettingPolicy.HOST;
import static cn.taketoday.blog.setting.MailSettingPolicy.PASSWORD;
import static cn.taketoday.blog.setting.MailSettingPolicy.PORT;
import static cn.taketoday.blog.setting.MailSettingPolicy.SECURITY;
import static cn.taketoday.blog.setting.MailSettingPolicy.USERNAME;
import static cn.taketoday.blog.setting.MailSettingPolicy.text;

/**
 * 从一次已提交的设置快照读取 SMTP 配置。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/14
 */
@Component
public final class MailSettings {

  private final SettingService settings;

  public MailSettings(SettingService settings) {
    this.settings = settings;
  }

  /**
   * 未设置 SMTP 主机时，继续使用部署提供的邮件配置。
   */
  public @Nullable Delivery delivery() {
    var snapshot = settings.readSnapshot(PASSWORD);
    String host = text(snapshot::value, HOST).strip();
    if (host.isEmpty()) {
      return null;
    }

    SmtpSecurity security = SmtpSecurity.fromValue(snapshot.value(SECURITY));
    boolean auth = Boolean.parseBoolean(snapshot.value(AUTH));
    String username = text(snapshot::value, USERNAME).strip();
    String from = text(snapshot::value, FROM).strip();
    int port = Integer.parseInt(snapshot.value(PORT));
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
    properties.setProperty("mail.smtp.connectiontimeout", "5000");
    properties.setProperty("mail.smtp.writetimeout", "5000");
    properties.setProperty("mail.smtp.timeout", "3000");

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

  public record Delivery(JavaMailSender sender, String from) {
  }

}
