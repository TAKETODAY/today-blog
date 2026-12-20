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

/**
 * 一次读取操作使用的设置快照。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/20
 */
public interface SettingSnapshot {

  /**
   * 获取快照中的非敏感设置值。
   *
   * @param id 设置键
   * @return 设置值，不存在时返回 {@code null}
   */
  @Nullable
  String getValue(String id);

  default <T extends @Nullable Object> T getValue(Setting<T> setting) {
    return setting.get(this::getValue);
  }

  /**
   * 解密快照中的敏感设置值。
   *
   * @return 解密后的敏感设置值
   * @throws IllegalStateException 敏感设置未设置、尚未迁移或无法解密
   */
  String secret();

}
