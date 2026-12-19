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

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * 后台配置项的有效值和显示定义。
 *
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/16
 */
public record SettingView(String name, @JsonInclude(Include.NON_NULL) @Nullable String value, boolean open,
        boolean secret, @JsonInclude(Include.NON_NULL) @Nullable Boolean configured,
        @JsonInclude(Include.NON_NULL) @Nullable String label,
        @Nullable String description, SettingValueType valueType,
        @JsonInclude(Include.NON_EMPTY) List<String> allowedValues,
        @JsonInclude(Include.NON_NULL) @Nullable String enumType,
        @JsonInclude(Include.NON_EMPTY) List<SettingEnumType.Option> enumOptions,
        boolean hasDefault, @JsonInclude(Include.NON_NULL) @Nullable String defaultValue) {
}
