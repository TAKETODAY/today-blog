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

import java.util.List;

/**
 * 模块声明的设置项定义，包含默认值和元数据。
 *
 * @param id 设置键，对应配置文件中的 {@code id}
 * @param name 设置显示名称，对应配置文件中的 {@code name}
 * @param isPublic 是否公开，对应配置文件中的 {@code public}
 * @param allowNull 是否允许显式保存 {@code null}；未限定取值的普通文本设置用此标记区分可留空和必填
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/09
 */
public record SettingDefinition(String id, @Nullable String defaultValue, boolean isPublic, boolean secret, boolean allowNull,
        @Nullable String name, @Nullable String description, SettingValueType valueType,
        SettingValueRules rules, @Nullable String enumType) {

  /**
   * 返回设置允许的值；未声明允许值时返回空列表。
   *
   * @return 允许值列表
   */
  public List<String> allowedValues() {
    return rules.allowedValues();
  }
}
