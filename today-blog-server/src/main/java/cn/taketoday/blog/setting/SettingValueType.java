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

import com.fasterxml.jackson.annotation.JsonProperty;

import infra.jdbc.type.EnumType;
import infra.jdbc.type.Enumerated;

/**
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 3.3 2026/4/2 12:58
 */
@Enumerated(EnumType.NAME)
public enum SettingValueType {
  bool,

  string,

  number,

  list,

  map,

  @JsonProperty("enum")
  enumeration;

  static SettingValueType fromDefinition(String name) {
    return switch (name) {
      case "bool" -> bool;
      case "string" -> string;
      case "number" -> number;
      case "list" -> list;
      case "map" -> map;
      case "enum" -> enumeration;
      default -> throw new IllegalArgumentException("Unknown setting value type: " + name);
    };
  }
}
