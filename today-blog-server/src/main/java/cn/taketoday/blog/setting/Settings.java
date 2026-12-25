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

import java.util.Optional;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/20
 */
public class Settings {

  protected final SettingValueProvider settings;

  public Settings(SettingValueProvider settings) {
    this.settings = settings;
  }

  /**
   * 直接读取指定的邮件设置属性。
   *
   * @param setting 设置属性
   * @param <T> 设置值类型
   * @return 转换后的设置值；未设置时返回 {@code null}
   */
  public <T> @Nullable T getValue(Setting<T> setting) {
    return setting.get(settings);
  }

  public <T> T required(Setting<T> setting) {
    return setting.required(settings);
  }

  public <T> Optional<T> optional(Setting<T> valueProvider) {
    return Optional.ofNullable(getValue(valueProvider));
  }

}
