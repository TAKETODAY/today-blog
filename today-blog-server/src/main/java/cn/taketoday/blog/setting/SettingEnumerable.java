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

import infra.lang.Enumerable;

/**
 * 可作为设置选项的枚举，为选项提供保存值和本地化消息标识。
 *
 * @param <T> 设置值的类型
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/20
 */
public interface SettingEnumerable<T> extends Enumerable<T> {

  /**
   * 返回选项的本地化消息标识。标签直接使用该标识查询，说明使用该标识加上 {@code .description} 后缀查询。
   * 例如，标识为 {@code smtp.security.none} 时，说明的消息键为 {@code smtp.security.none.description}。
   *
   * @return 独立于枚举常量名和保存值的消息标识
   */
  String getMessageId();
}
