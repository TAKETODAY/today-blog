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

/**
 * 从设置快照读取的条目。
 *
 * @param name 设置键
 * @param value 当前值；未设置或属于敏感设置时为 {@code null}
 * @param definition 设置定义；未声明的历史设置为 {@code null}
 * @param configured 是否为已配置的敏感设置
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/21
 */
public record SettingEntry(String name, @Nullable String value, @Nullable SettingDefinition definition, boolean configured) {
}
