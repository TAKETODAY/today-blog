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

package cn.taketoday.blog.setting;

import org.jspecify.annotations.Nullable;

import infra.stereotype.Component;

import static cn.taketoday.blog.mail.MailSettingProperties.PASSWORD_KEY;

/**
 * 为邮件投递提供来自同一份数据库快照的 SMTP 配置和凭据。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/18
 */
@Component
public final class SmtpSettingsSource {

  private final SettingService settings;

  public SmtpSettingsSource(SettingService settings) {
    this.settings = settings;
  }

  /**
   * 读取一份投递配置快照，凭据在使用时才解密。
   *
   * @return 本次投递使用的设置快照
   */
  public Snapshot read() {
    return new Snapshot(settings.readSnapshot(PASSWORD_KEY));
  }

  /**
   * 一次投递所用的设置快照。
   */
  public static final class Snapshot {

    private final SettingService.ReadSnapshot settings;

    private Snapshot(SettingService.ReadSnapshot settings) {
      this.settings = settings;
    }

    /**
     * 获取快照中的非敏感设置值。
     *
     * @param name 设置键
     * @return 设置值，不存在时返回 {@code null}
     */
    public @Nullable String value(String name) {
      return settings.value(name);
    }

    /**
     * 解密当前快照中的 SMTP 密码。
     *
     * @return 用于 SMTP 认证的密码
     * @throws IllegalStateException 凭据未设置、尚未迁移或无法解密
     */
    public String password() {
      return settings.secret();
    }
  }
}
