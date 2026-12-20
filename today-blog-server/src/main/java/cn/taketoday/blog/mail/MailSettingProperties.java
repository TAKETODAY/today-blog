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

import cn.taketoday.blog.setting.Setting;

/**
 * 邮件设置属性定义。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/19
 */
public final class MailSettingProperties {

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

  private MailSettingProperties() {
  }

}
