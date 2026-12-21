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

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * 启动时加载的设置分组，包含按声明顺序排列的设置定义。
 * 对外序列化时只提供分组摘要。
 *
 * @param id 分组标识，即设置键中第一个点号前的命名空间；{@code "."} 表示无命名空间
 * @param name 分组显示名称
 * @param description 分组描述
 * @param entries 不可修改的设置定义列表
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/15
 */
public record SettingGroup(String id, String name, String description, @JsonIgnore List<SettingDefinition> entries) {

  public SettingGroup {
    entries = List.copyOf(entries);
  }

  @JsonProperty("count")
  public int count() {
    return entries.size();
  }

}
