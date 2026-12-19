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

/**
 * 设置项按命名空间分组后的摘要。分组及其设置项数量在启动时确定，
 * 不随运行时的设置更新而变化。
 *
 * @param id 分组标识，即设置键中第一个点号前的命名空间；{@code "."} 表示无命名空间
 * @param count 分组内的设置项数量
 * @param name 分组显示名称；未定义时使用分组标识
 * @param description 分组描述；未定义时为空字符串
 * @author <a href="https://github.com/TAKETODAY">Harry Yang</a>
 * @since 4.0 2026/12/15
 */
public record SettingGroup(String id, int count, String name, String description) {

  public SettingGroup withCount(int count) {
    return new SettingGroup(id, count, name, description);
  }

}
